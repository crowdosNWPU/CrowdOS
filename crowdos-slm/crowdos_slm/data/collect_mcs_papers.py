"""Verified Mobile Crowdsensing (MCS) academic corpus collector.

Always seeds strictly verified papers:
  1. All 6 NWPU ``@PaperReference`` annotations dynamically parsed from CrowdOS 2.0
     ``ALGO/src/main/java/cn/crowdos/aaas/algorithms/*.java``.
  2. Verified foundational MCS classics:
     - Yang et al. (ACM MobiCom 2012, DOI 10.1145/2348543.2348567)
     - Andres et al. (ACM CCS 2013, DOI 10.1145/2508859.2516735)
  3. Verified NWPU CrowdOS platform reference (``@misc{crowdos_nwpu}``).

When ``--offline-seed-only`` is NOT passed, queries the official arXiv Atom API
(``https://export.arxiv.org/api/query``) with a polite rate limit (default 1.5s)
and optional OpenAlex API (``--use-openalex``, gracefully skipping on HTTP 429 or
timeouts). Zero anti-bot bypass, zero fabricated citations.

Outputs:
  - ``mcs_papers.jsonl`` — deduplicated structured paper records
  - ``mcs_papers_rag.jsonl`` — frozen RAG schema records (``source_type="mcs_papers"``)
  - ``corpus_stats.json`` — sanitized summary counts, NWPU count, year & source distributions
"""

from __future__ import annotations

import argparse
import hashlib
import json
import logging
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

from crowdos_slm.data.distill_crowdos_qa import parse_paper_references

LOGGER = logging.getLogger("crowdos_slm.collect_mcs_papers")

ARXIV_API_URL = "https://export.arxiv.org/api/query"
OPENALEX_API_URL = "https://api.openalex.org/works"
USER_AGENT = "CrowdOS-SLM-CorpusCollector/1.0 (+https://github.com/crowdosNWPU/CrowdOS)"

ATOM_NS = {
    "atom": "http://www.w3.org/2005/Atom",
    "arxiv": "http://arxiv.org/schemas/atom",
}

# Curated high-signal MCS queries (Priority 1: NWPU CrowdOS group; Priority 2: global MCS pillars)
ARXIV_QUERIES: List[Tuple[str, str, str]] = [
    # Priority 1: NWPU Prof. Zhiwen Yu / Bin Guo / Liang Wang / Chao Chen / Yan Liu group
    ("nwpu_zhiwen_yu", "nwpu", 'au:"Zhiwen Yu" AND (crowdsensing OR crowdsourcing OR "crowd sensing")'),
    ("nwpu_bin_guo", "nwpu", 'au:"Bin Guo" AND (crowdsensing OR crowdsourcing OR "crowd sensing")'),
    ("nwpu_liang_wang", "nwpu", 'au:"Liang Wang" AND (crowdsensing OR crowdsourcing)'),
    ("nwpu_crowdos", "nwpu", 'all:"CrowdOS" AND (crowdsensing OR crowdsourcing)'),
    ("nwpu_chao_chen", "nwpu", 'au:"Chao Chen" AND (crowdsensing OR crowdsourcing OR "crowd sensing")'),
    ("nwpu_yan_liu", "nwpu", 'au:"Yan Liu" AND (crowdsensing OR "crowd sensing")'),
    # Priority 2: Global MCS core pillars
    ("mcs_task_allocation", "task_allocation", '"mobile crowdsensing" AND "task allocation"'),
    ("mcs_truth_quality", "truth_discovery", '"mobile crowdsensing" AND ("truth discovery" OR "data quality")'),
    ("mcs_incentive_game", "incentive_mechanism", '"mobile crowdsensing" AND ("incentive" OR "Stackelberg" OR "auction")'),
    ("mcs_location_privacy", "location_privacy", '"mobile crowdsensing" AND ("differential privacy" OR "geo-indistinguishability" OR "location privacy")'),
    ("mcs_uav_hetero", "heterogeneous_uav_vehicular", '"mobile crowdsensing" AND ("UAV" OR "vehicular" OR "heterogeneous")'),
    ("mcs_sparse", "sparse_mcs", '"sparse mobile crowdsensing"'),
]

OPENALEX_QUERIES: List[Tuple[str, str]] = [
    ("oa_crowdos", "CrowdOS mobile crowdsensing Northwestern Polytechnical"),
    ("oa_mcs_task_alloc", "mobile crowdsensing task allocation"),
    ("oa_mcs_truth", "mobile crowdsensing truth discovery data quality"),
    ("oa_mcs_privacy", "mobile crowdsensing geo-indistinguishability differential privacy"),
    ("oa_mcs_incentive", "mobile crowdsensing Stackelberg incentive truthful auction"),
    ("oa_mcs_uav", "mobile crowdsensing UAV vehicular heterogeneous"),
]

MCS_RELEVANCE_TERMS = (
    "crowdsensing",
    "crowd sensing",
    "crowdsourcing",
    "crowd sourcing",
    "crowdos",
    "participatory sensing",
    "mobile phone sensing",
    "geo-indistinguishability",
    "spatial crowdsourcing",
    "truth discovery",
)

NWPU_AUTHOR_SIGNALS = (
    "zhiwen yu",
    "bin guo",
    "liang wang",
    "chao chen",
    "yan liu",
    "lei han",
    "zhiyong yu",
    "houchun yin",
    "dingqi yang",
    "crowdos group",
)

NWPU_AFFILIATION_SIGNALS = (
    "northwestern polytechnical university",
    "nwpu",
    "crowdos",
)


def _clean_text(text: str) -> str:
    return re.sub(r"\s+", " ", (text or "")).strip()


def _normalize_title(title: str) -> str:
    lowered = (title or "").lower().strip()
    lowered = re.sub(r"[^a-z0-9\u4e00-\u9fff]+", "", lowered)
    return lowered


def _stable_doc_id(paper_id: str) -> str:
    digest = hashlib.sha1(paper_id.encode("utf-8")).hexdigest()[:12]
    return f"paper_{digest}"


def is_nwpu_mcs_paper(record: Dict[str, Any]) -> bool:
    """Accurately tag whether a paper belongs to the NWPU CrowdOS / Yu-Guo-Wang MCS team."""
    if record.get("source") == "verified_crowdos_platform":
        return True
    authors_l = (record.get("authors") or "").lower()
    abstract_l = (record.get("abstract") or "").lower()
    title_l = (record.get("title") or "").lower()
    combined = f"{authors_l} {title_l} {abstract_l}"

    # Direct NWPU / CrowdOS mentions
    if any(sig in combined for sig in NWPU_AFFILIATION_SIGNALS):
        return True
    # Check NWPU faculty/researcher names (avoid bare surname false positives)
    if any(name in authors_l for name in ("zhiwen yu", "bin guo", "lei han", "zhiyong yu", "houchun yin")):
        return True
    # Liang Wang / Chao Chen / Yan Liu: confirm co-authorship with MCS context or NWPU coauthors
    mcs_context = any(term in f"{title_l} {abstract_l}" for term in MCS_RELEVANCE_TERMS)
    if mcs_context and any(name in authors_l for name in ("liang wang", "chao chen", "yan liu")):
        if any(co in authors_l for co in ("zhiwen yu", "bin guo", "daqing zhang", "qi han", "dingqi yang")):
            return True
        if record.get("source") == "verified_crowdos_paper_reference":
            return True
    return False


def infer_mcs_topics(title: str, abstract: str, extra_tags: Sequence[str] = ()) -> List[str]:
    """Infer standardized MCS topic tags strictly from title/abstract keywords."""
    text = f"{title} {abstract}".lower()
    topics = set()
    for t in extra_tags:
        if t and t != "nwpu":
            topics.add(t)

    keyword_rules = [
        ("task_allocation", ("task allocation", "task assignment", "multi-task", "worker selection", "participant selection")),
        ("dag_scheduling", ("task graph", "dag", "precedence", "dependency", "workflow")),
        ("multi_skill", ("multi-skill", "multi-skilled", "collaborative team", "skill")),
        ("robustness", ("robust", "reliability", "dropout", "uncertain", "redundant")),
        ("truth_discovery", ("truth discovery", "data quality", "malicious", "outlier", "quality estimation", "aggregation")),
        ("incentive_mechanism", ("incentive", "auction", "stackelberg", "truthful", "myerson", "budget", "payment", "pricing")),
        ("location_privacy", ("privacy", "differential privacy", "geo-indistinguishability", "laplace", "untrusted")),
        ("heterogeneous_uav_vehicular", ("uav", "drone", "vehicular", "vehicle", "heterogeneous", "unmanned")),
        ("sparse_mcs", ("sparse mobile crowdsensing", "sparse crowdsensing", "matrix completion", "compressive sensing")),
        ("crowdos_platform", ("crowdos", "operating system for crowdsourcing")),
    ]
    for topic, cues in keyword_rules:
        if any(cue in text for cue in cues):
            topics.add(topic)

    if not topics:
        topics.add("mobile_crowdsensing")
    return sorted(topics)


def _is_mcs_relevant(title: str, abstract: str) -> bool:
    haystack = f"{title} {abstract}".lower()
    return any(term in haystack for term in MCS_RELEVANCE_TERMS)


# ---------------------------------------------------------------------------
# Verified Seed Builder (Zero Fabrication)
# ---------------------------------------------------------------------------

def build_verified_seed_papers(repo_root: Path) -> List[Dict[str, Any]]:
    """Build strictly verified seed paper records from CrowdOS @PaperReference & MCS classics."""
    seeds: List[Dict[str, Any]] = []
    repo_root = Path(repo_root).resolve()

    # 1. All 6 @PaperReference annotations parsed live from CrowdOS 2.0 ALGO/ sources
    parsed_refs = parse_paper_references(repo_root)
    for ref in parsed_refs:
        algo_name = ref.get("algorithm", "")
        title = _clean_text(ref.get("title", ""))
        authors = _clean_text(ref.get("authors", ""))
        venue = _clean_text(ref.get("venue", ""))
        year = int(ref.get("year", 0))
        category = _clean_text(ref.get("category", ""))
        summary = _clean_text(ref.get("summary", ""))
        constraints = ref.get("constraints", [])

        abstract = (
            f"{summary} "
            f"Implemented in CrowdOS 2.0 as SPI algorithm '{algo_name}' "
            f"(category: {category}; constraints: {', '.join(constraints) if constraints else 'CrowdOS kernel constraints'})."
        ).strip()
        rec: Dict[str, Any] = {
            "paper_id": f"crowdos-spi:{algo_name}",
            "title": title,
            "authors": authors,
            "year": year,
            "venue_or_source": venue,
            "abstract": abstract,
            "url": f"https://github.com/crowdosNWPU/CrowdOS/blob/main/{ref.get('source_file', '')}",
            "source": "verified_crowdos_paper_reference",
            "query_tags": ["verified_crowdos_spi", category.lower().replace(" ", "_")],
            "crowdos_algorithm": algo_name,
            "verified_seed": True,
        }
        rec["topics"] = infer_mcs_topics(title, abstract)
        rec["is_nwpu_team"] = is_nwpu_mcs_paper(rec)
        seeds.append(rec)

    # 2. Verified NWPU CrowdOS open-source platform reference (@misc{crowdos_nwpu} from README.md)
    crowdos_ref: Dict[str, Any] = {
        "paper_id": "crowdos:nwpu_platform",
        "title": "CrowdOS: An Ubiquitous Operating System for Crowdsourcing and Mobile Crowd Sensing",
        "authors": "CrowdOS Group, Northwestern Polytechnical University",
        "year": 2025,
        "venue_or_source": "Open-Source Platform (OpenAtom Foundation / NWPU)",
        "abstract": (
            "CrowdOS is an open-source ubiquitous operating system for crowdsourcing and mobile crowdsensing (MCS) "
            "developed by the CrowdOS Group at Northwestern Polytechnical University (NWPU) and hosted under the "
            "OpenAtom Foundation. CrowdOS 2.0 integrates a pluggable Java 8 kernel, 13 built-in and SPI scheduling "
            "algorithms (including 6 verified @PaperReference top-venue papers), TRO truth discovery, GeoLife/Foursquare/Taxi "
            "research benchmarking with LaTeX/BibTeX/SVG export, Human-UAV-Vehicle (HMT) heterogeneous scheduling, "
            "planar Laplace Geo-Indistinguishability, Stackelberg/Myerson IR/DSIC incentive auditing, campus HTTPS/QR field "
            "deployment, and an 11-tool MCP + live Web AI Agent."
        ),
        "url": "https://github.com/crowdosNWPU/CrowdOS",
        "source": "verified_crowdos_platform",
        "query_tags": ["verified_crowdos_platform", "nwpu"],
        "verified_seed": True,
    }
    crowdos_ref["topics"] = infer_mcs_topics(crowdos_ref["title"], crowdos_ref["abstract"], ["crowdos_platform"])
    crowdos_ref["is_nwpu_team"] = True
    seeds.append(crowdos_ref)

    # 3. Verified Foundational MCS Classics (cited in CrowdOS 2.0 Stackelberg & Geo-DP implementations)
    foundational: List[Dict[str, Any]] = [
        {
            "paper_id": "doi:10.1145/2348543.2348567",
            "title": "Crowdsourcing to Smartphones: Incentive Mechanism Design for Mobile Phone Sensing",
            "authors": "Dejun Yang, Guoliang Xue, Xi Fang, Jian Tang",
            "year": 2012,
            "venue_or_source": "ACM MobiCom",
            "abstract": (
                "Foundational mobile phone sensing incentive mechanism study introducing two canonical models: "
                "(1) a platform-centric model formulated as a Stackelberg game where the platform acts as leader "
                "announcing a total reward and smartphone users respond as followers to reach a unique Stackelberg "
                "Equilibrium maximizing platform utility; and (2) a user-centric reverse-auction model achieving "
                "computational efficiency, Individual Rationality (IR), profitability, and truthfulness (DSIC). "
                "Provides the theoretical foundation referenced by CrowdOS StackelbergIncentiveMechanism."
            ),
            "url": "https://doi.org/10.1145/2348543.2348567",
            "source": "verified_foundational_classic",
            "query_tags": ["verified_classic", "incentive_mechanism"],
            "verified_seed": True,
        },
        {
            "paper_id": "doi:10.1145/2508859.2516735",
            "title": "Geo-Indistinguishability: Differential Privacy for Location-Based Systems",
            "authors": "Miguel E. Andrés, Nicolás E. Bordenabe, Konstantinos Chatzikokolakis, Catuscia Palamidessi",
            "year": 2013,
            "venue_or_source": "ACM CCS",
            "abstract": (
                "Introduces Geo-Indistinguishability, a formal location privacy notion generalizing differential privacy "
                "to arbitrary Euclidean distances so that two locations within radius r remain statistically "
                "indistinguishable up to exp(epsilon * r). Achieves epsilon-geo-indistinguishability in 2D via the "
                "planar Laplace mechanism with density D_epsilon(x0)(x) = (epsilon^2 / (2*pi)) * exp(-epsilon * d(x0, x)), "
                "polar sampling theta ~ U[0, 2*pi) and radial distance r ~ Gamma(2, epsilon) yielding expected "
                "perturbation distance E[r] = 2 / epsilon. Implemented directly in CrowdOS PrivacyLocationConstraint."
            ),
            "url": "https://doi.org/10.1145/2508859.2516735",
            "source": "verified_foundational_classic",
            "query_tags": ["verified_classic", "location_privacy"],
            "verified_seed": True,
        },
    ]
    for rec in foundational:
        rec["topics"] = infer_mcs_topics(rec["title"], rec["abstract"])
        rec["is_nwpu_team"] = False
        seeds.append(rec)

    return seeds


# ---------------------------------------------------------------------------
# Live Official arXiv Atom API Collector (Stdlib HTTP + XML, Polite Rate Limit)
# ---------------------------------------------------------------------------

def _http_get_text(url: str, timeout: int = 20, retries: int = 1) -> Optional[str]:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    for attempt in range(retries + 1):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                if getattr(resp, "status", 200) != 200:
                    return None
                return resp.read().decode("utf-8", errors="replace")
        except urllib.error.HTTPError as exc:
            LOGGER.warning("HTTP %s fetching %s (attempt %d/%d)", exc.code, url, attempt + 1, retries + 1)
            if exc.code in (429, 503) and attempt < retries:
                time.sleep(3.0 * (attempt + 1))
                continue
            return None
        except Exception as exc:
            LOGGER.warning("Network error fetching %s: %s", url, exc)
            return None
    return None


def parse_arxiv_atom_xml(xml_text: str, query_tag: str, topic_hint: str) -> List[Dict[str, Any]]:
    """Parse official arXiv Atom XML feed into verified paper records."""
    records: List[Dict[str, Any]] = []
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError as exc:
        LOGGER.warning("Failed to parse arXiv XML for %s: %s", query_tag, exc)
        return records

    for entry in root.findall("atom:entry", ATOM_NS):
        raw_id = _clean_text(entry.findtext("atom:id", default="", namespaces=ATOM_NS))
        title = _clean_text(entry.findtext("atom:title", default="", namespaces=ATOM_NS))
        abstract = _clean_text(entry.findtext("atom:summary", default="", namespaces=ATOM_NS))
        published = _clean_text(entry.findtext("atom:published", default="", namespaces=ATOM_NS))
        if not raw_id or not title or not abstract:
            continue

        # Enforce MCS domain relevance (avoids off-topic author homonym collisions)
        if not _is_mcs_relevant(title, abstract):
            continue

        arxiv_id_match = re.search(r"arxiv\.org/abs/([^\s?#]+)", raw_id)
        arxiv_short = arxiv_id_match.group(1) if arxiv_id_match else raw_id.rsplit("/", 1)[-1]
        arxiv_base = re.sub(r"v\d+$", "", arxiv_short)

        authors_list = [
            _clean_text(a.findtext("atom:name", default="", namespaces=ATOM_NS))
            for a in entry.findall("atom:author", ATOM_NS)
        ]
        authors = ", ".join(a for a in authors_list if a)
        if not authors:
            continue

        year = 0
        if len(published) >= 4 and published[:4].isdigit():
            year = int(published[:4])

        journal_ref = _clean_text(entry.findtext("arxiv:journal_ref", default="", namespaces=ATOM_NS))
        doi = _clean_text(entry.findtext("arxiv:doi", default="", namespaces=ATOM_NS))
        primary_cat_elem = entry.find("arxiv:primary_category", ATOM_NS)
        primary_cat = primary_cat_elem.attrib.get("term", "cs.CY") if primary_cat_elem is not None else "cs.CY"

        venue = journal_ref if journal_ref else f"arXiv:{arxiv_base} ({primary_cat})"
        rec: Dict[str, Any] = {
            "paper_id": f"arxiv:{arxiv_base}",
            "title": title,
            "authors": authors,
            "year": year,
            "venue_or_source": venue,
            "abstract": abstract,
            "url": f"https://arxiv.org/abs/{arxiv_base}",
            "source": "arxiv_api",
            "query_tags": [query_tag],
            "primary_category": primary_cat,
            "verified_seed": False,
        }
        if doi:
            rec["doi"] = doi
        rec["topics"] = infer_mcs_topics(title, abstract, [topic_hint])
        rec["is_nwpu_team"] = is_nwpu_mcs_paper(rec)
        records.append(rec)

    return records


def fetch_arxiv_papers(
    queries: Sequence[Tuple[str, str, str]] = ARXIV_QUERIES,
    max_per_query: int = 25,
    delay_seconds: float = 1.5,
    timeout: int = 20,
) -> List[Dict[str, Any]]:
    """Query the official arXiv Atom API across curated MCS queries with polite rate limiting."""
    collected: List[Dict[str, Any]] = []
    for idx, (q_tag, topic_hint, search_query) in enumerate(queries):
        if idx > 0 and delay_seconds > 0:
            time.sleep(delay_seconds)
        params = urllib.parse.urlencode(
            {
                "search_query": search_query,
                "start": 0,
                "max_results": max_per_query,
                "sortBy": "relevance",
                "sortOrder": "descending",
            }
        )
        url = f"{ARXIV_API_URL}?{params}"
        LOGGER.info("Querying arXiv [%s] (max=%d)...", q_tag, max_per_query)
        xml_text = _http_get_text(url, timeout=timeout, retries=1)
        if not xml_text:
            LOGGER.warning("Skipping arXiv query [%s] due to empty/failed response.", q_tag)
            continue
        parsed = parse_arxiv_atom_xml(xml_text, query_tag=q_tag, topic_hint=topic_hint)
        LOGGER.info("  -> kept %d MCS-relevant papers for [%s]", len(parsed), q_tag)
        collected.extend(parsed)
    return collected


# ---------------------------------------------------------------------------
# Optional OpenAlex API Collector (Gracefully Skips HTTP 429 / Timeout)
# ---------------------------------------------------------------------------

def _reconstruct_openalex_abstract(inverted_index: Optional[Dict[str, List[int]]]) -> str:
    if not inverted_index or not isinstance(inverted_index, dict):
        return ""
    pos_word: List[Tuple[int, str]] = []
    for word, positions in inverted_index.items():
        if not isinstance(positions, list):
            continue
        for pos in positions:
            if isinstance(pos, int):
                pos_word.append((pos, word))
    if not pos_word:
        return ""
    pos_word.sort(key=lambda pair: pair[0])
    return _clean_text(" ".join(w for _, w in pos_word))


def fetch_openalex_papers(
    queries: Sequence[Tuple[str, str]] = OPENALEX_QUERIES,
    max_per_query: int = 15,
    delay_seconds: float = 1.0,
    timeout: int = 15,
) -> List[Dict[str, Any]]:
    """Optionally query OpenAlex open-access works API; gracefully skips HTTP 429/errors."""
    collected: List[Dict[str, Any]] = []
    for idx, (q_tag, search_text) in enumerate(queries):
        if idx > 0 and delay_seconds > 0:
            time.sleep(delay_seconds)
        params = urllib.parse.urlencode(
            {
                "search": search_text,
                "per-page": max_per_query,
                "filter": "has_abstract:true",
            }
        )
        url = f"{OPENALEX_API_URL}?{params}"
        raw_json = _http_get_text(url, timeout=timeout, retries=0)
        if not raw_json:
            LOGGER.warning("OpenAlex query [%s] skipped (HTTP 429/timeout/unavailable).", q_tag)
            continue
        try:
            payload = json.loads(raw_json)
        except json.JSONDecodeError:
            continue
        for work in payload.get("results", []):
            title = _clean_text(work.get("title") or work.get("display_name") or "")
            abstract = _reconstruct_openalex_abstract(work.get("abstract_inverted_index"))
            if not title or not abstract or not _is_mcs_relevant(title, abstract):
                continue
            authorships = work.get("authorships") or []
            authors = ", ".join(
                _clean_text((a.get("author") or {}).get("display_name") or "")
                for a in authorships
                if (a.get("author") or {}).get("display_name")
            )
            if not authors:
                continue
            year = int(work.get("publication_year") or 0)
            doi = (work.get("doi") or "").strip()
            oa_id = (work.get("id") or "").rsplit("/", 1)[-1]
            paper_id = f"doi:{doi.replace('https://doi.org/', '')}" if doi else f"openalex:{oa_id}"
            primary_loc = work.get("primary_location") or {}
            source_obj = primary_loc.get("source") or {}
            venue = _clean_text(source_obj.get("display_name") or "OpenAlex")
            rec: Dict[str, Any] = {
                "paper_id": paper_id,
                "title": title,
                "authors": authors,
                "year": year,
                "venue_or_source": venue,
                "abstract": abstract,
                "url": doi or work.get("id") or "",
                "source": "openalex_api",
                "query_tags": [q_tag],
                "verified_seed": False,
            }
            rec["topics"] = infer_mcs_topics(title, abstract)
            rec["is_nwpu_team"] = is_nwpu_mcs_paper(rec)
            collected.append(rec)
    return collected


# ---------------------------------------------------------------------------
# Deduplication, Frozen RAG Conversion & Main Entrypoint
# ---------------------------------------------------------------------------

def deduplicate_papers(records: Sequence[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """Deduplicate by normalized title and paper_id, preserving verified seeds first."""
    by_norm_title: Dict[str, Dict[str, Any]] = {}
    seen_ids = set()
    ordered: List[Dict[str, Any]] = []

    for rec in records:
        pid = (rec.get("paper_id") or "").strip()
        norm_t = _normalize_title(rec.get("title") or "")
        if not pid or not norm_t:
            continue

        if norm_t in by_norm_title:
            existing = by_norm_title[norm_t]
            # Merge query tags & topics without overwriting verified seed metadata
            merged_tags = sorted(set(existing.get("query_tags", [])) | set(rec.get("query_tags", [])))
            merged_topics = sorted(set(existing.get("topics", [])) | set(rec.get("topics", [])))
            existing["query_tags"] = merged_tags
            existing["topics"] = merged_topics
            if not existing.get("is_nwpu_team") and rec.get("is_nwpu_team"):
                existing["is_nwpu_team"] = True
            if existing.get("verified_seed") and rec.get("source") == "arxiv_api" and not existing.get("arxiv_url"):
                existing["arxiv_url"] = rec.get("url", "")
            continue

        if pid in seen_ids:
            continue
        seen_ids.add(pid)
        rec_copy = dict(rec)
        by_norm_title[norm_t] = rec_copy
        ordered.append(rec_copy)

    # Sort: verified seeds first, then NWPU team papers, then newest year descending, then title
    ordered.sort(
        key=lambda r: (
            0 if r.get("verified_seed") else 1,
            0 if r.get("is_nwpu_team") else 1,
            -(int(r.get("year") or 0)),
            (r.get("title") or "").lower(),
        )
    )
    return ordered


def paper_to_rag_record(paper: Dict[str, Any]) -> Dict[str, Any]:
    """Convert a verified paper record into the frozen RAG corpus schema."""
    paper_id = paper["paper_id"]
    title = paper["title"]
    authors = paper["authors"]
    year = paper.get("year") or "n.d."
    venue = paper.get("venue_or_source") or paper.get("source", "arXiv")
    url = paper.get("url", "")
    topics = paper.get("topics", [])
    algo_note = (
        f"\nCrowdOS Algorithm: {paper['crowdos_algorithm']} (verified @PaperReference)"
        if paper.get("crowdos_algorithm")
        else ""
    )
    nwpu_label = "NWPU CrowdOS / MCS Research Group" if paper.get("is_nwpu_team") else "MCS Literature"
    citation = f"{authors}. \"{title}\". {venue} ({year}). [{paper_id}]"
    text = (
        f"Title: {title}\n"
        f"Authors: {authors}\n"
        f"Venue / Source: {venue} ({year})\n"
        f"Paper ID: {paper_id}\n"
        f"URL: {url}\n"
        f"Topics: {', '.join(topics)}"
        f"{algo_note}\n"
        f"Abstract / Summary: {paper.get('abstract', '')}"
    )
    return {
        "doc_id": _stable_doc_id(paper_id),
        "source_type": "mcs_papers",
        "title": title,
        "section": nwpu_label,
        "citation": citation,
        "text": text,
        "metadata": {
            "paper_id": paper_id,
            "authors": authors,
            "year": paper.get("year", 0),
            "venue_or_source": venue,
            "url": url,
            "source": paper.get("source", ""),
            "is_nwpu_team": bool(paper.get("is_nwpu_team", False)),
            "verified_seed": bool(paper.get("verified_seed", False)),
            "topics": topics,
            "crowdos_algorithm": paper.get("crowdos_algorithm", ""),
        },
    }


def collect_papers(
    repo_root: Path,
    out_dir: Path,
    max_per_query: int = 25,
    offline_seed_only: bool = False,
    use_openalex: bool = False,
    delay_seconds: float = 1.5,
) -> Dict[str, Any]:
    """Collect verified MCS papers, deduplicate, and write JSONL + RAG + stats."""
    out_dir = Path(out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    all_records: List[Dict[str, Any]] = build_verified_seed_papers(repo_root)
    if not offline_seed_only:
        all_records.extend(
            fetch_arxiv_papers(
                queries=ARXIV_QUERIES,
                max_per_query=max_per_query,
                delay_seconds=delay_seconds,
            )
        )
        if use_openalex:
            all_records.extend(
                fetch_openalex_papers(
                    queries=OPENALEX_QUERIES,
                    max_per_query=min(max_per_query, 15),
                    delay_seconds=max(1.0, delay_seconds * 0.7),
                )
            )

    deduped = deduplicate_papers(all_records)
    rag_records = [paper_to_rag_record(p) for p in deduped]

    papers_path = out_dir / "mcs_papers.jsonl"
    rag_path = out_dir / "mcs_papers_rag.jsonl"
    stats_path = out_dir / "corpus_stats.json"

    with papers_path.open("w", encoding="utf-8", newline="\n") as fh:
        for row in deduped:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")

    with rag_path.open("w", encoding="utf-8", newline="\n") as fh:
        for doc in rag_records:
            fh.write(json.dumps(doc, ensure_ascii=False) + "\n")

    year_dist: Dict[str, int] = {}
    source_dist: Dict[str, int] = {}
    topic_dist: Dict[str, int] = {}
    for p in deduped:
        y_key = str(p.get("year") or "unknown")
        year_dist[y_key] = year_dist.get(y_key, 0) + 1
        src = p.get("source", "unknown")
        source_dist[src] = source_dist.get(src, 0) + 1
        for t in p.get("topics", []):
            topic_dist[t] = topic_dist.get(t, 0) + 1

    stats = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "offline_seed_only": bool(offline_seed_only),
        "use_openalex": bool(use_openalex),
        "total_papers": len(deduped),
        "nwpu_team_count": sum(1 for p in deduped if p.get("is_nwpu_team")),
        "verified_seed_count": sum(1 for p in deduped if p.get("verified_seed")),
        "live_fetched_count": sum(1 for p in deduped if not p.get("verified_seed")),
        "year_distribution": dict(sorted(year_dist.items())),
        "source_breakdown": dict(sorted(source_dist.items())),
        "topic_distribution": dict(sorted(topic_dist.items())),
        "outputs": {
            "papers_file": papers_path.name,
            "rag_file": rag_path.name,
        },
    }
    stats_path.write_text(json.dumps(stats, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return stats


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Collect strictly verified NWPU & global MCS papers from CrowdOS @PaperReference and official arXiv API."
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(".."),
        help="Path to the CrowdOS 2.0 Git repository root.",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        required=True,
        help="Output directory for mcs_papers.jsonl, mcs_papers_rag.jsonl, and corpus_stats.json.",
    )
    parser.add_argument(
        "--max-per-query",
        type=int,
        default=25,
        help="Maximum arXiv results fetched per query (default: 25).",
    )
    parser.add_argument(
        "--delay",
        type=float,
        default=1.5,
        help="Polite delay in seconds between live API calls (default: 1.5).",
    )
    parser.add_argument(
        "--offline-seed-only",
        action="store_true",
        help="Emit only verified local seeds (6 @PaperReference + CrowdOS + Yang 2012 + Andres 2013) without network calls.",
    )
    parser.add_argument(
        "--use-openalex",
        action="store_true",
        help="Also query OpenAlex API (gracefully skips on HTTP 429 or timeout).",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    logging.basicConfig(level=logging.INFO, format="[%(levelname)s] %(message)s")
    args = build_arg_parser().parse_args(argv)
    stats = collect_papers(
        repo_root=args.repo_root,
        out_dir=args.out_dir,
        max_per_query=args.max_per_query,
        offline_seed_only=args.offline_seed_only,
        use_openalex=args.use_openalex,
        delay_seconds=args.delay,
    )
    print(json.dumps(stats, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
