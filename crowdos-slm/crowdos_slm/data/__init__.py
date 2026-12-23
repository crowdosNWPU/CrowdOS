"""Data distillation, verified MCS paper collection, and decontaminated SFT dataset builders."""

from __future__ import annotations

from crowdos_slm.data.build_sft_dataset import (
    build_dataset,
    decontaminate_examples,
    generate_paper_qa_pairs,
    jaccard_similarity,
    normalize_for_dedup,
)
from crowdos_slm.data.collect_mcs_papers import (
    build_verified_seed_papers,
    collect_papers,
    is_nwpu_mcs_paper,
)
from crowdos_slm.data.distill_crowdos_qa import (
    distill_repository,
    parse_algorithms,
    parse_cli_commands,
    parse_mcp_tools,
    parse_paper_references,
    parse_properties,
    parse_rest_endpoints,
    parse_web_agent_tools,
)

__all__ = [
    "build_dataset",
    "build_verified_seed_papers",
    "collect_papers",
    "decontaminate_examples",
    "distill_repository",
    "generate_paper_qa_pairs",
    "is_nwpu_mcs_paper",
    "jaccard_similarity",
    "normalize_for_dedup",
    "parse_algorithms",
    "parse_cli_commands",
    "parse_mcp_tools",
    "parse_paper_references",
    "parse_properties",
    "parse_rest_endpoints",
    "parse_web_agent_tools",
]
