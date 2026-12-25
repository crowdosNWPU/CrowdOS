# Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#   https://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Zero-dependency HTTP client for CrowdOS v1.8.3 REST APIs.

Uses only the Python 3.9+ standard library (`urllib.request`, `urllib.parse`,
`json`, `dataclasses`, `typing`, `pathlib`).
"""

from __future__ import annotations

import json
import os
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List, Mapping, Optional, Sequence, Tuple, Union

API_KEY_HEADER = "X-CrowdOS-Api-Key"
WORKSPACE_HEADER = "X-CrowdOS-Workspace"
DEFAULT_WORKSPACE_ID = "ws-default"

_TASK_FIELD_ALIASES: Dict[str, str] = {
    "name": "title",
    "title": "title",
    "reward": "rewardPool",
    "reward_pool": "rewardPool",
    "rewardPool": "rewardPool",
    "required_abilities": "requiredSkills",
    "requiredAbilities": "requiredSkills",
    "required_skills": "requiredSkills",
    "requiredSkills": "requiredSkills",
    "min_worker_tier": "minWorkerTier",
    "gold_standard": "goldStandard",
    "gold_expected_numeric": "goldExpectedNumeric",
    "gold_numeric_tolerance": "goldNumericTolerance",
    "gold_expected_category": "goldExpectedCategory",
    "form_template_id": "formTemplateId",
    "workspace_id": "workspaceId",
    "require_second_review": "requireSecondReview",
    "annotation_labels": "annotationLabels",
}

DATASET_EXPORT_FORMATS: Tuple[str, ...] = (
    "STANDARD",
    "YOLO",
    "COCO",
    "HUGGINGFACE",
    "GEOPACKAGE",
)

PAYOUT_CSV_TEMPLATES: Tuple[str, ...] = (
    "STANDARD",
    "CAMPUS_HR",
    "ALIPAY_BATCH",
)

PAYOUT_METHODS: Tuple[str, ...] = (
    "ALIPAY",
    "WECHAT_QR",
    "BANK_CAMPUS",
    "CUSTOM",
)

_PARTICIPANT_FIELD_ALIASES: Dict[str, str] = {
    "abilities": "skills",
    "skills": "skills",
}

_POLYGON_FIELD_ALIASES: Dict[str, str] = {
    "name": "title",
    "title": "title",
    "reward": "rewardPerTask",
    "reward_per_task": "rewardPerTask",
    "required_abilities": "requiredSkills",
    "requiredAbilities": "requiredSkills",
    "required_skills": "requiredSkills",
    "requiredSkills": "requiredSkills",
}


def _snake_to_camel(key: str) -> str:
    """Convert snake_case keyword arguments to CrowdOS camelCase JSON keys."""
    if "_" not in key:
        return key
    parts = key.split("_")
    head = parts[0]
    tail = "".join(part[:1].upper() + part[1:] for part in parts[1:] if part)
    return head + tail


def _map_kwargs(
    kwargs: Mapping[str, Any],
    aliases: Optional[Mapping[str, str]] = None,
) -> Dict[str, Any]:
    """Normalize snake_case/alias kwargs into a CrowdOS JSON payload dict."""
    mapped: Dict[str, Any] = {}
    alias_map = aliases or {}
    for raw_key, value in kwargs.items():
        if value is None:
            continue
        target_key = alias_map.get(raw_key, _snake_to_camel(raw_key))
        mapped[target_key] = value
    return mapped


def _normalize_polygon(polygon: Sequence[Any]) -> List[Dict[str, float]]:
    """Normalize polygon vertices into CrowdOS GeoPointDto dicts ({lat, lng})."""
    vertices: List[Dict[str, float]] = []
    for item in polygon:
        if isinstance(item, GeoPoint):
            vertices.append({"lat": float(item.lat), "lng": float(item.lng)})
        elif isinstance(item, Mapping):
            if "lat" in item and "lng" in item:
                vertices.append({"lat": float(item["lat"]), "lng": float(item["lng"])})
            elif "latitude" in item and "longitude" in item:
                vertices.append(
                    {"lat": float(item["latitude"]), "lng": float(item["longitude"])}
                )
            else:
                raise ValueError(
                    "Polygon vertex dict must contain 'lat'/'lng' or 'latitude'/'longitude'"
                )
        elif isinstance(item, (list, tuple)) and len(item) >= 2:
            vertices.append({"lat": float(item[0]), "lng": float(item[1])})
        else:
            raise ValueError(
                "Each polygon vertex must be a GeoPoint, {'lat', 'lng'} dict, or (lat, lng) pair"
            )
    return vertices


def _write_bytes_if_requested(
    data: bytes,
    output_path: Optional[Union[str, os.PathLike[str]]],
) -> None:
    if output_path is None:
        return
    target = Path(output_path)
    if target.parent and not target.parent.exists():
        target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)


def _normalize_annotations(
    annotations: Sequence[Union["AnnotationBox", Mapping[str, Any]]],
) -> List[Dict[str, Any]]:
    """Normalize 2D bounding-box annotations into CrowdOS JSON dicts."""
    normalized: List[Dict[str, Any]] = []
    for item in annotations:
        if isinstance(item, AnnotationBox):
            normalized.append(item.to_dict())
        elif isinstance(item, Mapping):
            mapped = _map_kwargs(item)
            for coord_key in ("x", "y", "width", "height"):
                if coord_key in mapped:
                    mapped[coord_key] = float(mapped[coord_key])
            if "confidence" in mapped:
                mapped["confidence"] = float(mapped["confidence"])
            if "annotatedAt" in mapped:
                mapped["annotatedAt"] = int(mapped["annotatedAt"])
            normalized.append(mapped)
        else:
            raise ValueError(
                "Each annotation must be an AnnotationBox or a mapping with label/x/y/width/height"
            )
    return normalized


@dataclass(frozen=True)
class GeoPoint:
    """WGS84 geographic coordinate pair used by spatial task decomposition."""

    lat: float
    lng: float


@dataclass(frozen=True)
class AnnotationBox:
    """Normalized 2D bounding-box annotation in image coordinates [0.0, 1.0]."""

    label: str
    x: float
    y: float
    width: float
    height: float
    id: Optional[str] = None
    confidence: Optional[float] = None
    annotated_by: Optional[str] = None
    annotated_at: Optional[int] = None

    def to_dict(self) -> Dict[str, Any]:
        """Serialize into a CrowdOS v1.8.0 AnnotationBox JSON dict."""
        data: Dict[str, Any] = {
            "label": self.label,
            "x": float(self.x),
            "y": float(self.y),
            "width": float(self.width),
            "height": float(self.height),
        }
        if self.id is not None:
            data["id"] = self.id
        if self.confidence is not None:
            data["confidence"] = float(self.confidence)
        if self.annotated_by is not None:
            data["annotatedBy"] = self.annotated_by
        if self.annotated_at is not None:
            data["annotatedAt"] = int(self.annotated_at)
        return data


@dataclass(frozen=True)
class CrowdOSConfig:
    """Immutable connection configuration for :class:`CrowdOSClient`."""

    base_url: str
    api_key: Optional[str] = None
    workspace_id: Optional[str] = DEFAULT_WORKSPACE_ID
    timeout: float = 15.0


class CrowdOSError(Exception):
    """Exception raised when a CrowdOS API call fails or returns HTTP >= 400."""

    def __init__(self, status_code: int, message: str, body: Any = None) -> None:
        self.status_code = int(status_code)
        self.message = str(message)
        self.body = body
        super().__init__(f"CrowdOS HTTP {self.status_code}: {self.message}")


class CrowdOSClient:
    """Official zero-dependency Python client for CrowdOS v1.8.3.

    Automatically attaches ``X-CrowdOS-Api-Key`` (when configured) and
    ``X-CrowdOS-Workspace`` headers to every request.
    """

    def __init__(
        self,
        base_url: str,
        api_key: Optional[str] = None,
        workspace_id: Optional[str] = DEFAULT_WORKSPACE_ID,
        timeout: float = 15.0,
    ) -> None:
        cleaned_url = (base_url or "").strip().rstrip("/")
        if not cleaned_url:
            raise ValueError("base_url must not be empty")
        cleaned_key = api_key.strip() if isinstance(api_key, str) and api_key.strip() else None
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        self.config = CrowdOSConfig(
            base_url=cleaned_url,
            api_key=cleaned_key,
            workspace_id=cleaned_ws,
            timeout=float(timeout),
        )
        self.base_url = self.config.base_url
        self.api_key = self.config.api_key
        self.workspace_id = self.config.workspace_id
        self.timeout = self.config.timeout

    # ------------------------------------------------------------------
    # Low-level HTTP transport
    # ------------------------------------------------------------------

    def _build_headers(
        self,
        accept: str = "application/json",
        has_json_body: bool = False,
        workspace_id: Optional[str] = None,
    ) -> Dict[str, str]:
        headers: Dict[str, str] = {
            "Accept": accept,
            "User-Agent": "crowdos-python-sdk/1.8.3",
        }
        if has_json_body:
            headers["Content-Type"] = "application/json; charset=utf-8"
        if self.api_key:
            headers[API_KEY_HEADER] = self.api_key
        effective_ws = workspace_id if workspace_id is not None else self.workspace_id
        if effective_ws:
            headers[WORKSPACE_HEADER] = effective_ws
        return headers

    def _build_url(
        self,
        path: str,
        query: Optional[Mapping[str, Any]] = None,
    ) -> str:
        normalized_path = path if path.startswith("/") else f"/{path}"
        url = f"{self.base_url}{normalized_path}"
        if query:
            pairs: List[Tuple[str, str]] = []
            for key, value in query.items():
                if value is None:
                    continue
                if isinstance(value, bool):
                    pairs.append((key, "true" if value else "false"))
                else:
                    pairs.append((key, str(value)))
            if pairs:
                url = f"{url}?{urllib.parse.urlencode(pairs)}"
        return url

    @staticmethod
    def _parse_error_body(raw_bytes: bytes) -> Tuple[Any, Optional[str]]:
        if not raw_bytes:
            return None, None
        text = raw_bytes.decode("utf-8", errors="replace").strip()
        if not text:
            return None, None
        try:
            parsed = json.loads(text)
            if isinstance(parsed, dict):
                msg = parsed.get("message") or parsed.get("error")
                return parsed, str(msg) if msg else text
            return parsed, text
        except json.JSONDecodeError:
            return text, text

    def _request_raw(
        self,
        method: str,
        path: str,
        *,
        payload: Optional[Any] = None,
        query: Optional[Mapping[str, Any]] = None,
        accept: str = "application/json",
        workspace_id: Optional[str] = None,
    ) -> bytes:
        url = self._build_url(path, query=query)
        data: Optional[bytes] = None
        if payload is not None:
            data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        headers = self._build_headers(
            accept=accept,
            has_json_body=data is not None,
            workspace_id=workspace_id,
        )
        req = urllib.request.Request(url=url, data=data, headers=headers, method=method.upper())
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                status = getattr(resp, "status", resp.getcode())
                raw = resp.read()
                if status >= 400:
                    parsed_body, msg = self._parse_error_body(raw)
                    raise CrowdOSError(
                        status_code=status,
                        message=msg or f"HTTP {status}",
                        body=parsed_body,
                    )
                return raw
        except urllib.error.HTTPError as exc:
            raw_err = b""
            try:
                raw_err = exc.read()
            except Exception:
                raw_err = b""
            parsed_body, msg = self._parse_error_body(raw_err)
            raise CrowdOSError(
                status_code=exc.code,
                message=msg or str(exc.reason) or f"HTTP {exc.code}",
                body=parsed_body,
            ) from exc
        except urllib.error.URLError as exc:
            raise CrowdOSError(
                status_code=0,
                message=f"Network error contacting {url}: {exc.reason}",
                body=None,
            ) from exc

    def _request_json(
        self,
        method: str,
        path: str,
        *,
        payload: Optional[Any] = None,
        query: Optional[Mapping[str, Any]] = None,
        workspace_id: Optional[str] = None,
    ) -> Any:
        raw = self._request_raw(
            method,
            path,
            payload=payload,
            query=query,
            accept="application/json",
            workspace_id=workspace_id,
        )
        if not raw:
            return None
        text = raw.decode("utf-8", errors="replace").strip()
        if not text:
            return None
        try:
            return json.loads(text)
        except json.JSONDecodeError as exc:
            raise CrowdOSError(
                status_code=500,
                message=f"Invalid JSON response from {path}: {exc}",
                body=text,
            ) from exc

    # ------------------------------------------------------------------
    # System & Storage Endpoints
    # ------------------------------------------------------------------

    def health(self) -> Dict[str, Any]:
        """Fetch server health and live runtime counters (``GET /api/v1/system/health``)."""
        return self._request_json("GET", "/api/v1/system/health")

    def get_snapshot(self, workspace_id: Optional[str] = None) -> Dict[str, Any]:
        """Fetch point-in-time live snapshot (``GET /api/v1/system/snapshot``)."""
        query = {"workspaceId": workspace_id} if workspace_id is not None else None
        return self._request_json(
            "GET",
            "/api/v1/system/snapshot",
            query=query,
            workspace_id=workspace_id,
        )

    def get_media_storage_status(self) -> Dict[str, Any]:
        """Inspect active media storage backend (LOCAL or S3/MinIO) status."""
        return self._request_json("GET", "/api/v1/system/media-storage")

    # ------------------------------------------------------------------
    # Multi-Tenant Workspace Endpoints (v1.8.0)
    # ------------------------------------------------------------------

    def list_workspaces(self) -> List[Dict[str, Any]]:
        """List all project workspaces (``GET /api/v1/workspaces``)."""
        return self._request_json("GET", "/api/v1/workspaces")

    def create_workspace(
        self,
        name: str,
        slug: str,
        description: str = "",
    ) -> Dict[str, Any]:
        """Create a new project workspace (``POST /api/v1/workspaces``)."""
        payload: Dict[str, Any] = {
            "name": name,
            "slug": slug,
            "description": description,
        }
        return self._request_json("POST", "/api/v1/workspaces", payload=payload)

    # ------------------------------------------------------------------
    # Task Lifecycle & Spatial Decomposition Endpoints
    # ------------------------------------------------------------------

    def create_task(
        self,
        name: str,
        x: float,
        y: float,
        task_type: str = "NUMERIC",
        **kwargs: Any,
    ) -> Dict[str, Any]:
        """Create a live crowdsensing task (``POST /api/v1/tasks``).

        Common optional kwargs:
            ``latitude``, ``longitude``, ``reward`` (mapped to ``rewardPool``),
            ``min_worker_tier``, ``gold_standard``, ``gold_expected_numeric``,
            ``gold_numeric_tolerance``, ``gold_expected_category``,
            ``required_abilities`` (mapped to ``requiredSkills``),
            ``form_template_id``, ``workspace_id``, ``description``,
            ``min_submissions``, ``verification_mode``, ``open_for_claim``,
            ``geofence_meters``, ``sla_minutes``, ``require_watermark``,
            ``require_second_review``, ``annotation_labels``.
        """
        extra = _map_kwargs(kwargs, _TASK_FIELD_ALIASES)
        effective_ws = extra.get("workspaceId") or self.workspace_id
        payload: Dict[str, Any] = {
            "title": name,
            "x": float(x),
            "y": float(y),
            "taskType": task_type,
        }
        payload.update(extra)
        if effective_ws and "workspaceId" not in payload:
            payload["workspaceId"] = effective_ws
        return self._request_json(
            "POST",
            "/api/v1/tasks",
            payload=payload,
            workspace_id=effective_ws,
        )

    def list_tasks(self, workspace_id: Optional[str] = None) -> List[Dict[str, Any]]:
        """List live tasks scoped to a workspace (``GET /api/v1/tasks``)."""
        query = {"workspaceId": workspace_id} if workspace_id is not None else None
        return self._request_json(
            "GET",
            "/api/v1/tasks",
            query=query,
            workspace_id=workspace_id,
        )

    def get_task(self, task_id: str) -> Dict[str, Any]:
        """Fetch a single live task by ID (``GET /api/v1/tasks/{taskId}``)."""
        encoded = urllib.parse.quote(str(task_id), safe="")
        return self._request_json("GET", f"/api/v1/tasks/{encoded}")

    def dispatch(
        self,
        algorithm: str = "DefaultAlgo",
        task_ids: Optional[Sequence[str]] = None,
        privacy_epsilon: Optional[float] = None,
    ) -> Dict[str, Any]:
        """Dispatch ready tasks via the chosen algorithm (``POST /api/v1/tasks/dispatch``)."""
        payload: Dict[str, Any] = {"algorithm": algorithm}
        if task_ids is not None:
            payload["taskIds"] = list(task_ids)
        if privacy_epsilon is not None:
            payload["privacyEpsilon"] = float(privacy_epsilon)
        return self._request_json("POST", "/api/v1/tasks/dispatch", payload=payload)

    def decompose_polygon(
        self,
        name: str,
        polygon: Sequence[Any],
        grid_rows: int = 2,
        grid_cols: int = 2,
        **kwargs: Any,
    ) -> Dict[str, Any]:
        """Decompose a WGS84 polygon into gridded sub-tasks (``POST /api/v1/tasks/decompose/polygon``)."""
        extra = _map_kwargs(kwargs, _POLYGON_FIELD_ALIASES)
        payload: Dict[str, Any] = {
            "title": name,
            "vertices": _normalize_polygon(polygon),
            "gridRows": int(grid_rows),
            "gridCols": int(grid_cols),
        }
        payload.update(extra)
        return self._request_json("POST", "/api/v1/tasks/decompose/polygon", payload=payload)

    # ------------------------------------------------------------------
    # Participant & Submission Endpoints
    # ------------------------------------------------------------------

    def register_participant(
        self,
        name: str,
        x: float = 50.0,
        y: float = 50.0,
        abilities: Optional[Sequence[str]] = None,
        **kwargs: Any,
    ) -> Dict[str, Any]:
        """Register a human or virtual participant (``POST /api/v1/participants``)."""
        extra = _map_kwargs(kwargs, _PARTICIPANT_FIELD_ALIASES)
        payload: Dict[str, Any] = {
            "name": name,
            "x": float(x),
            "y": float(y),
        }
        if abilities is not None:
            payload["skills"] = list(abilities)
        payload.update(extra)
        return self._request_json("POST", "/api/v1/participants", payload=payload)

    def submit_data(
        self,
        task_id: str,
        participant_id: str,
        value: Any = None,
        **kwargs: Any,
    ) -> Dict[str, Any]:
        """Submit sensing data for a task (``POST /api/v1/tasks/{taskId}/submissions``)."""
        encoded = urllib.parse.quote(str(task_id), safe="")
        extra = _map_kwargs(kwargs)
        payload: Dict[str, Any] = {"participantId": participant_id}
        if value is not None:
            if isinstance(value, (int, float)) and not isinstance(value, bool):
                payload["numericValue"] = float(value)
            elif isinstance(value, str):
                payload["categoryValue"] = value
                payload["payload"] = value
            else:
                payload["payload"] = json.dumps(value, ensure_ascii=False)
        payload.update(extra)
        return self._request_json("POST", f"/api/v1/tasks/{encoded}/submissions", payload=payload)

    # ------------------------------------------------------------------
    # Field-to-Dataset QA: 2D Annotations & Worker Appeals (v1.8.0)
    # ------------------------------------------------------------------

    def save_annotations(
        self,
        task_id: str,
        submission_id: str,
        annotations: Sequence[Union[AnnotationBox, Mapping[str, Any]]],
        reviewer: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Save normalized 2D bounding-box annotations on a submission
        (``PUT /api/v1/tasks/{taskId}/submissions/{submissionId}/annotations``).
        """
        encoded_task = urllib.parse.quote(str(task_id), safe="")
        encoded_sub = urllib.parse.quote(str(submission_id), safe="")
        payload: Dict[str, Any] = {
            "annotations": _normalize_annotations(annotations),
        }
        if reviewer is not None:
            payload["reviewer"] = reviewer
        return self._request_json(
            "PUT",
            f"/api/v1/tasks/{encoded_task}/submissions/{encoded_sub}/annotations",
            payload=payload,
        )

    def submit_appeal(
        self,
        task_id: str,
        submission_id: str,
        participant_id: str,
        reason: str,
    ) -> Dict[str, Any]:
        """Submit a worker appeal for a rejected submission
        (``POST /api/v1/tasks/{taskId}/submissions/{submissionId}/appeal``).
        """
        encoded_task = urllib.parse.quote(str(task_id), safe="")
        encoded_sub = urllib.parse.quote(str(submission_id), safe="")
        payload: Dict[str, Any] = {
            "participantId": participant_id,
            "reason": reason,
        }
        return self._request_json(
            "POST",
            f"/api/v1/tasks/{encoded_task}/submissions/{encoded_sub}/appeal",
            payload=payload,
        )

    def resolve_appeal(
        self,
        task_id: str,
        submission_id: str,
        decision: str,
        note: str = "",
        reviewer: Optional[str] = None,
        restore_credibility: bool = True,
    ) -> Dict[str, Any]:
        """Resolve a pending worker appeal with ``UPHOLD`` or ``DENY``
        (``POST /api/v1/tasks/{taskId}/submissions/{submissionId}/appeal/resolve``).
        """
        encoded_task = urllib.parse.quote(str(task_id), safe="")
        encoded_sub = urllib.parse.quote(str(submission_id), safe="")
        payload: Dict[str, Any] = {
            "decision": str(decision).strip().upper(),
            "note": note,
            "restoreCredibility": bool(restore_credibility),
        }
        if reviewer is not None:
            payload["reviewer"] = reviewer
        return self._request_json(
            "POST",
            f"/api/v1/tasks/{encoded_task}/submissions/{encoded_sub}/appeal/resolve",
            payload=payload,
        )

    # ------------------------------------------------------------------
    # Auditable Worker Payout Batches (v1.8.0)
    # ------------------------------------------------------------------

    def list_payout_batches(
        self,
        workspace_id: Optional[str] = None,
    ) -> List[Dict[str, Any]]:
        """List auditable worker payout batches (``GET /api/v1/payout-batches``)."""
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "GET",
            "/api/v1/payout-batches",
            query=query,
            workspace_id=cleaned_ws,
        )

    def create_payout_batch(
        self,
        title: str,
        notes: str = "",
        workspace_id: Optional[str] = None,
        created_by: Optional[str] = None,
        gateway_id: Optional[str] = None,
        withdrawal_request_ids: Optional[Sequence[str]] = None,
    ) -> Dict[str, Any]:
        """Freeze unpaid approved submissions (or selected withdrawal requests) into a locked payout batch
        (``POST /api/v1/payout-batches``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        effective_ws = cleaned_ws or self.workspace_id
        payload: Dict[str, Any] = {
            "title": title,
            "notes": notes,
        }
        if effective_ws:
            payload["workspaceId"] = effective_ws
        if created_by is not None:
            payload["createdBy"] = created_by
        if gateway_id is not None and str(gateway_id).strip():
            payload["gatewayId"] = str(gateway_id).strip().upper()
        if withdrawal_request_ids is not None:
            payload["withdrawalRequestIds"] = list(withdrawal_request_ids)
        return self._request_json(
            "POST",
            "/api/v1/payout-batches",
            payload=payload,
            workspace_id=effective_ws,
        )

    def mark_payout_batch_paid(
        self,
        batch_id: str,
        paid_by: Optional[str] = None,
        notes: str = "",
    ) -> Dict[str, Any]:
        """Mark a locked payout batch as PAID
        (``POST /api/v1/payout-batches/{batchId}/mark-paid``).
        """
        encoded = urllib.parse.quote(str(batch_id), safe="")
        payload: Dict[str, Any] = {"notes": notes}
        if paid_by is not None:
            payload["paidBy"] = paid_by
        return self._request_json(
            "POST",
            f"/api/v1/payout-batches/{encoded}/mark-paid",
            payload=payload,
        )

    def download_payout_batch_csv(
        self,
        batch_id: str,
        output_path: Optional[Union[str, os.PathLike[str]]] = None,
        template: Optional[str] = None,
    ) -> str:
        """Download the UTF-8 reconciliation CSV for a payout batch and optionally save it to disk
        (``GET /api/v1/payout-batches/{batchId}/export.csv``).
        """
        encoded = urllib.parse.quote(str(batch_id), safe="")
        query: Optional[Dict[str, Any]] = None
        if template is not None and str(template).strip():
            query = {"template": str(template).strip().upper()}
        raw = self._request_raw(
            "GET",
            f"/api/v1/payout-batches/{encoded}/export.csv",
            query=query,
            accept="text/csv, text/plain, */*",
        )
        _write_bytes_if_requested(raw, output_path)
        return raw.decode("utf-8-sig", errors="replace")

    def export_payout_batch_csv(
        self,
        batch_id: str,
        template: str = "STANDARD",
        output_path: Optional[Union[str, os.PathLike[str]]] = None,
    ) -> str:
        """Export a payout batch CSV using a financial template
        (``STANDARD``, ``CAMPUS_HR``, or ``ALIPAY_BATCH``)
        (``GET /api/v1/payout-batches/{batchId}/export.csv?template=...``).
        """
        normalized_template = (template or "STANDARD").strip().upper()
        return self.download_payout_batch_csv(
            batch_id=batch_id,
            output_path=output_path,
            template=normalized_template,
        )

    # ------------------------------------------------------------------
    # Deliverable Export Endpoints
    # ------------------------------------------------------------------

    def download_dataset_zip(
        self,
        output_path: Optional[Union[str, os.PathLike[str]]] = None,
        export_format: str = "STANDARD",
        only_approved: bool = False,
        workspace_id: Optional[str] = None,
        campaign_id: str = "current",
    ) -> bytes:
        """Download a campaign dataset ZIP archive in STANDARD, YOLO, COCO,
        HUGGINGFACE, or GEOPACKAGE format and optionally save it to disk.
        """
        encoded = urllib.parse.quote(str(campaign_id), safe="")
        normalized_format = (export_format or "STANDARD").strip().upper()
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query: Dict[str, Any] = {
            "format": normalized_format,
            "onlyApproved": bool(only_approved),
        }
        if cleaned_ws is not None:
            query["workspaceId"] = cleaned_ws
        raw = self._request_raw(
            "GET",
            f"/api/v1/campaigns/{encoded}/export/dataset.zip",
            query=query,
            accept="application/zip, application/octet-stream, */*",
            workspace_id=cleaned_ws,
        )
        _write_bytes_if_requested(raw, output_path)
        return raw

    def download_payout_csv(
        self,
        output_path: Optional[Union[str, os.PathLike[str]]] = None,
        campaign_id: str = "current",
    ) -> str:
        """Download the UTF-8 worker payout CSV sheet and optionally save it to disk."""
        encoded = urllib.parse.quote(str(campaign_id), safe="")
        raw = self._request_raw(
            "GET",
            f"/api/v1/campaigns/{encoded}/export/payout.csv",
            accept="text/csv, text/plain, */*",
        )
        _write_bytes_if_requested(raw, output_path)
        return raw.decode("utf-8-sig", errors="replace")

    # ------------------------------------------------------------------
    # v1.8.2 Participant Eviction, Online Task Edit, Batch Actions,
    # Runtime RBAC Toggle & Built-in Demo Scene Lifecycle
    # ------------------------------------------------------------------

    def delete_participant(
        self,
        participant_id: str,
        purge_profile: bool = False,
    ) -> Dict[str, Any]:
        """Evict a participant from the active runtime pool
        (``DELETE /api/v1/participants/{id}?purgeProfile=false``).
        """
        encoded = urllib.parse.quote(str(participant_id), safe="")
        return self._request_json(
            "DELETE",
            f"/api/v1/participants/{encoded}",
            query={"purgeProfile": bool(purge_profile)},
        )

    def update_task(
        self,
        task_id: str,
        **kwargs: Any,
    ) -> Dict[str, Any]:
        """Online-edit mutable fields of an active non-settled task
        (``PUT /api/v1/tasks/{id}``).
        """
        encoded = urllib.parse.quote(str(task_id), safe="")
        payload = _map_kwargs(kwargs, _TASK_FIELD_ALIASES)
        return self._request_json("PUT", f"/api/v1/tasks/{encoded}", payload=payload)

    def batch_task_action(
        self,
        action: str,
        task_ids: Sequence[str],
        algorithm: Optional[str] = None,
        close_reason: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Execute batch ``DELETE``, ``CLOSE``, or ``DISPATCH`` across task IDs
        (``POST /api/v1/tasks/batch``).
        """
        payload: Dict[str, Any] = {
            "action": str(action).strip().upper(),
            "taskIds": list(task_ids),
        }
        if algorithm is not None:
            payload["algorithm"] = algorithm
        if close_reason is not None:
            payload["closeReason"] = close_reason
        return self._request_json("POST", "/api/v1/tasks/batch", payload=payload)

    def update_auth_settings(
        self,
        enabled: bool,
        worker_invite_code: Optional[str] = None,
        allow_member_self_publish: Optional[bool] = None,
    ) -> Dict[str, Any]:
        """Toggle runtime RBAC enforcement, optional worker invite code, and bilateral
        MEMBER self-publishing mode (``PUT /api/v1/auth/settings``).
        """
        payload: Dict[str, Any] = {"enabled": bool(enabled)}
        if worker_invite_code is not None:
            payload["workerInviteCode"] = worker_invite_code
        if allow_member_self_publish is not None:
            payload["allowMemberSelfPublish"] = bool(allow_member_self_publish)
        return self._request_json("PUT", "/api/v1/auth/settings", payload=payload)

    def seed_demo_scene(self) -> Dict[str, Any]:
        """Seed the built-in NWPU Chang'an Campus demo scene
        (``POST /api/v1/demo/seed``).
        """
        return self._request_json("POST", "/api/v1/demo/seed", payload={})

    def clear_demo_data(
        self,
        clear_virtual_only: bool = False,
        clear_all: bool = True,
    ) -> Dict[str, Any]:
        """Clear virtual-only participants or all active scene data
        (``POST /api/v1/demo/clear``).
        """
        payload: Dict[str, Any] = {
            "clearVirtualOnly": bool(clear_virtual_only),
            "clearAll": False if clear_virtual_only else bool(clear_all),
        }
        return self._request_json("POST", "/api/v1/demo/clear", payload=payload)

    # ------------------------------------------------------------------
    # v1.8.3 Milestone 15: Task Recycle Bin, Global Audit Logs & Auto-Sandbox
    # ------------------------------------------------------------------

    def delete_task(
        self,
        task_id: str,
        force: bool = False,
        reason: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Soft-delete a task into the Recycle Bin
        (``DELETE /api/v1/tasks/{taskId}?force=false&reason=...``).
        """
        encoded = urllib.parse.quote(str(task_id), safe="")
        query: Dict[str, Any] = {"force": bool(force)}
        if reason is not None and str(reason).strip():
            query["reason"] = str(reason).strip()
        return self._request_json("DELETE", f"/api/v1/tasks/{encoded}", query=query)

    def list_task_trash(
        self,
        workspace_id: Optional[str] = None,
    ) -> List[Dict[str, Any]]:
        """List soft-deleted tasks in the Recycle Bin
        (``GET /api/v1/tasks/trash``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "GET",
            "/api/v1/tasks/trash",
            query=query,
            workspace_id=cleaned_ws,
        )

    def restore_task(self, task_id: str) -> Dict[str, Any]:
        """Restore a soft-deleted task from the Recycle Bin
        (``POST /api/v1/tasks/{taskId}/restore``).
        """
        encoded = urllib.parse.quote(str(task_id), safe="")
        return self._request_json("POST", f"/api/v1/tasks/{encoded}/restore", payload={})

    def purge_task(self, task_id: str) -> Dict[str, Any]:
        """Permanently purge a soft-deleted task from the Recycle Bin (ADMIN only)
        (``DELETE /api/v1/tasks/{taskId}/purge``).
        """
        encoded = urllib.parse.quote(str(task_id), safe="")
        return self._request_json("DELETE", f"/api/v1/tasks/{encoded}/purge")

    def list_audit_logs(
        self,
        action: Optional[str] = None,
        actor: Optional[str] = None,
        limit: Optional[int] = None,
        workspace_id: Optional[str] = None,
    ) -> List[Dict[str, Any]]:
        """Query global governance audit logs (ADMIN only, strictly read-only)
        (``GET /api/v1/audit-logs``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query: Dict[str, Any] = {}
        if action is not None and str(action).strip():
            query["action"] = str(action).strip()
        if actor is not None and str(actor).strip():
            query["actor"] = str(actor).strip()
        if limit is not None:
            query["limit"] = int(limit)
        if cleaned_ws is not None:
            query["workspaceId"] = cleaned_ws
        return self._request_json(
            "GET",
            "/api/v1/audit-logs",
            query=query or None,
            workspace_id=cleaned_ws,
        )

    def export_audit_logs_csv(
        self,
        action: Optional[str] = None,
        actor: Optional[str] = None,
        limit: Optional[int] = None,
        workspace_id: Optional[str] = None,
        output_path: Optional[Union[str, os.PathLike[str]]] = None,
    ) -> str:
        """Download UTF-8 BOM audit logs CSV and optionally save raw bytes to disk
        (``GET /api/v1/audit-logs/export.csv``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query: Dict[str, Any] = {}
        if action is not None and str(action).strip():
            query["action"] = str(action).strip()
        if actor is not None and str(actor).strip():
            query["actor"] = str(actor).strip()
        if limit is not None:
            query["limit"] = int(limit)
        if cleaned_ws is not None:
            query["workspaceId"] = cleaned_ws
        raw = self._request_raw(
            "GET",
            "/api/v1/audit-logs/export.csv",
            query=query or None,
            accept="text/csv, text/plain, */*",
            workspace_id=cleaned_ws,
        )
        _write_bytes_if_requested(raw, output_path)
        return raw.decode("utf-8-sig", errors="replace")

    def get_sandbox_status(
        self,
        workspace_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Inspect public Auto-Sandbox configuration and active guest workspace status
        (``GET /api/v1/demo/sandbox-status``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "GET",
            "/api/v1/demo/sandbox-status",
            query=query,
            workspace_id=cleaned_ws,
        )

    def create_sandbox_session(
        self,
        seed_demo: Optional[bool] = None,
        reset_existing: Optional[bool] = None,
        existing_workspace_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Create or reset an isolated guest sandbox workspace
        (``POST /api/v1/demo/sandbox-session``).
        """
        payload: Dict[str, Any] = {}
        if seed_demo is not None:
            payload["seedDemo"] = bool(seed_demo)
        if reset_existing is not None:
            payload["resetExisting"] = bool(reset_existing)
        if existing_workspace_id is not None and str(existing_workspace_id).strip():
            payload["existingWorkspaceId"] = str(existing_workspace_id).strip()
        return self._request_json("POST", "/api/v1/demo/sandbox-session", payload=payload)

    # ------------------------------------------------------------------
    # v1.8.3 Milestone 16: Payout Profiles, Worker Wallet, Withdrawals & SPI Gateways
    # ------------------------------------------------------------------

    def get_payout_profile(
        self,
        participant_id: str,
        workspace_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Fetch a participant's masked payout profile & QR attachment metadata
        (``GET /api/v1/participants/{id}/payout-profile``).
        """
        encoded = urllib.parse.quote(str(participant_id), safe="")
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "GET",
            f"/api/v1/participants/{encoded}/payout-profile",
            query=query,
            workspace_id=cleaned_ws,
        )

    def update_payout_profile(
        self,
        participant_id: str,
        payout_method: str = "ALIPAY",
        account_name: Optional[str] = None,
        account_number: Optional[str] = None,
        bank_or_school_unit: Optional[str] = None,
        qr_media_id: Optional[str] = None,
        workspace_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Update a participant's AES-256-GCM encrypted payout profile
        (``PUT /api/v1/participants/{id}/payout-profile``).
        """
        encoded = urllib.parse.quote(str(participant_id), safe="")
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        payload: Dict[str, Any] = {
            "payoutMethod": str(payout_method or "ALIPAY").strip().upper(),
        }
        if account_name is not None:
            payload["accountName"] = account_name
        if account_number is not None:
            payload["accountNumber"] = account_number
        if bank_or_school_unit is not None:
            payload["bankOrSchoolUnit"] = bank_or_school_unit
        if qr_media_id is not None:
            payload["qrMediaId"] = qr_media_id
        if cleaned_ws is not None:
            payload["workspaceId"] = cleaned_ws
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "PUT",
            f"/api/v1/participants/{encoded}/payout-profile",
            payload=payload,
            query=query,
            workspace_id=cleaned_ws,
        )

    def get_worker_wallet(
        self,
        participant_id: str,
        workspace_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Fetch a worker's personal electronic wallet (balances, ledger & withdrawals)
        (``GET /api/v1/participants/{id}/wallet``).
        """
        encoded = urllib.parse.quote(str(participant_id), safe="")
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "GET",
            f"/api/v1/participants/{encoded}/wallet",
            query=query,
            workspace_id=cleaned_ws,
        )

    def create_withdrawal(
        self,
        participant_id: str,
        amount_cny: Optional[float] = None,
        note: Optional[str] = None,
        workspace_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Submit a worker withdrawal/settlement request against available wallet balance
        (``POST /api/v1/withdrawals``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        payload: Dict[str, Any] = {"participantId": participant_id}
        if amount_cny is not None:
            payload["amountCny"] = float(amount_cny)
        if note is not None:
            payload["note"] = note
        if cleaned_ws is not None:
            payload["workspaceId"] = cleaned_ws
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "POST",
            "/api/v1/withdrawals",
            payload=payload,
            query=query,
            workspace_id=cleaned_ws,
        )

    def list_withdrawals(
        self,
        status: Optional[str] = None,
        participant_id: Optional[str] = None,
        workspace_id: Optional[str] = None,
    ) -> List[Dict[str, Any]]:
        """List worker withdrawal requests scoped to workspace/participant/status
        (``GET /api/v1/withdrawals``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query: Dict[str, Any] = {}
        if status is not None and str(status).strip():
            query["status"] = str(status).strip().upper()
        if participant_id is not None and str(participant_id).strip():
            query["participantId"] = str(participant_id).strip()
        if cleaned_ws is not None:
            query["workspaceId"] = cleaned_ws
        return self._request_json(
            "GET",
            "/api/v1/withdrawals",
            query=query or None,
            workspace_id=cleaned_ws,
        )

    def reject_withdrawal(
        self,
        request_id: str,
        reason: Optional[str] = None,
        note: Optional[str] = None,
        processed_by: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Reject a PENDING withdrawal request and return balance to the worker's wallet
        (``POST /api/v1/withdrawals/{id}/reject``).
        """
        encoded = urllib.parse.quote(str(request_id), safe="")
        payload: Dict[str, Any] = {}
        if reason is not None:
            payload["reason"] = reason
        if note is not None:
            payload["note"] = note
        if processed_by is not None:
            payload["processedBy"] = processed_by
        return self._request_json(
            "POST",
            f"/api/v1/withdrawals/{encoded}/reject",
            payload=payload,
        )

    def list_payout_gateways(
        self,
        workspace_id: Optional[str] = None,
    ) -> List[Dict[str, Any]]:
        """List discovered SPI ``PayoutGatewayProvider`` implementations & risk guard policy
        (``GET /api/v1/payout-gateways``).
        """
        cleaned_ws = (
            workspace_id.strip()
            if isinstance(workspace_id, str) and workspace_id.strip()
            else None
        )
        query = {"workspaceId": cleaned_ws} if cleaned_ws is not None else None
        return self._request_json(
            "GET",
            "/api/v1/payout-gateways",
            query=query,
            workspace_id=cleaned_ws,
        )

    def approve_payout_batch(
        self,
        batch_id: str,
        approved_by: Optional[str] = None,
        single_admin_confirm_token: Optional[str] = None,
        note: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Approve a LOCKED payout batch after dual-approval validation
        (``POST /api/v1/payout-batches/{batchId}/approve``).
        """
        encoded = urllib.parse.quote(str(batch_id), safe="")
        payload: Dict[str, Any] = {}
        if approved_by is not None:
            payload["approvedBy"] = approved_by
        if single_admin_confirm_token is not None:
            payload["singleAdminConfirmToken"] = single_admin_confirm_token
        if note is not None:
            payload["note"] = note
        return self._request_json(
            "POST",
            f"/api/v1/payout-batches/{encoded}/approve",
            payload=payload,
        )

    def execute_payout_batch(
        self,
        batch_id: str,
        gateway_id: Optional[str] = None,
        idempotency_key: Optional[str] = None,
        executed_by: Optional[str] = None,
        single_admin_confirm_token: Optional[str] = None,
        notes: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Execute disbursement via an SPI payout gateway with 4-guard risk protection and idempotency
        (``POST /api/v1/payout-batches/{batchId}/execute``).
        """
        encoded = urllib.parse.quote(str(batch_id), safe="")
        payload: Dict[str, Any] = {}
        if gateway_id is not None and str(gateway_id).strip():
            payload["gatewayId"] = str(gateway_id).strip().upper()
        if idempotency_key is not None and str(idempotency_key).strip():
            payload["idempotencyKey"] = str(idempotency_key).strip()
        if executed_by is not None:
            payload["executedBy"] = executed_by
        if single_admin_confirm_token is not None:
            payload["singleAdminConfirmToken"] = single_admin_confirm_token
        if notes is not None:
            payload["notes"] = notes
        return self._request_json(
            "POST",
            f"/api/v1/payout-batches/{encoded}/execute",
            payload=payload,
        )

    def attach_payout_receipt(
        self,
        batch_id: str,
        receipt_media_id: str,
        notes: Optional[str] = None,
        uploaded_by: Optional[str] = None,
    ) -> Dict[str, Any]:
        """Bind an uploaded payment receipt media attachment to a payout batch
        (``POST /api/v1/payout-batches/{batchId}/receipt``).
        """
        encoded = urllib.parse.quote(str(batch_id), safe="")
        payload: Dict[str, Any] = {"receiptMediaId": receipt_media_id}
        if notes is not None:
            payload["notes"] = notes
        if uploaded_by is not None:
            payload["uploadedBy"] = uploaded_by
        return self._request_json(
            "POST",
            f"/api/v1/payout-batches/{encoded}/receipt",
            payload=payload,
        )
