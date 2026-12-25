# CrowdOS Python SDK (`crowdos-sdk` v1.8.3)

Official **zero-dependency** Python 3.9+ SDK for the CrowdOS v1.8.3 REST API. Built strictly on the Python standard library (`urllib.request`, `json`, `dataclasses`, `typing`) with first-class support for scoped API keys (`X-CrowdOS-Api-Key`), multi-tenant workspaces (`X-CrowdOS-Workspace`), gold-standard tasks, worker qualification tiers, spatial polygon decomposition, Field-to-Dataset multi-format AI dataset exports (`STANDARD`, `YOLO`, `COCO`, `HUGGINGFACE`, `GEOPACKAGE`), 2D bounding-box annotations, worker appeals, bilateral RBAC & Recycle Bin governance, global audit logs, guest auto-sandbox isolation, encrypted worker payout profiles, electronic wallets, withdrawals, and pluggable payout gateway SPI execution.

## Installation

```bash
pip install ./sdk/python
```

Or import directly by adding `sdk/python` to `PYTHONPATH` (zero external dependencies required).

## 10-Line Quickstart

```python
from crowdos_sdk import CrowdOSClient

client = CrowdOSClient("http://127.0.0.1:8080", api_key="crdos_live_your_key", workspace_id="ws-default")
worker = client.register_participant("Alice", x=48.0, y=52.0, abilities=["camera", "noise"])
task = client.create_task("Library Noise Check", x=50.0, y=50.0, reward=12.0, required_abilities=["noise"])
dispatch_res = client.dispatch(algorithm="DefaultAlgo")
client.submit_data(task["id"], worker["id"], 46.5, sensor_readings={"ambientNoiseDb": 46.5})
latest = client.get_task(task["id"])
print("Task status:", latest["status"], "Dispatched:", dispatch_res["dispatchedTaskCount"])
client.download_dataset_zip("crowdos-dataset.zip")
csv_text = client.download_payout_csv("crowdos-payout.csv")
print(csv_text.splitlines()[0])
```

## API Coverage

| Method | CrowdOS v1.8.3 Endpoint |
| --- | --- |
| `health()` | `GET /api/v1/system/health` |
| `get_snapshot(workspace_id=None)` | `GET /api/v1/system/snapshot` |
| `get_media_storage_status()` | `GET /api/v1/system/media-storage` |
| `list_workspaces()` | `GET /api/v1/workspaces` |
| `create_workspace(name, slug, description="")` | `POST /api/v1/workspaces` |
| `create_task(name, x, y, task_type="NUMERIC", **kwargs)` | `POST /api/v1/tasks` |
| `list_tasks(workspace_id=None)` | `GET /api/v1/tasks` |
| `get_task(task_id)` | `GET /api/v1/tasks/{taskId}` |
| `update_task(task_id, **kwargs)` | `PUT /api/v1/tasks/{taskId}` |
| `delete_task(task_id, force=False, reason=None)` | `DELETE /api/v1/tasks/{taskId}` |
| `batch_task_action(action, task_ids, ...)` | `POST /api/v1/tasks/batch` |
| `list_task_trash(workspace_id=None)` | `GET /api/v1/tasks/trash` |
| `restore_task(task_id)` | `POST /api/v1/tasks/{taskId}/restore` |
| `purge_task(task_id)` | `DELETE /api/v1/tasks/{taskId}/purge` |
| `dispatch(algorithm="DefaultAlgo")` | `POST /api/v1/tasks/dispatch` |
| `register_participant(name, x=50.0, y=50.0, abilities=None, **kwargs)` | `POST /api/v1/participants` |
| `delete_participant(participant_id, purge_profile=False)` | `DELETE /api/v1/participants/{id}` |
| `submit_data(task_id, participant_id, value, **kwargs)` | `POST /api/v1/tasks/{taskId}/submissions` |
| `decompose_polygon(name, polygon, grid_rows=2, grid_cols=2, **kwargs)` | `POST /api/v1/tasks/decompose/polygon` |
| `save_annotations(task_id, submission_id, annotations, reviewer=None)` | `PUT /api/v1/tasks/{taskId}/submissions/{submissionId}/annotations` |
| `submit_appeal(task_id, submission_id, participant_id, reason)` | `POST /api/v1/tasks/{taskId}/submissions/{submissionId}/appeal` |
| `resolve_appeal(task_id, submission_id, decision, note="", reviewer=None, restore_credibility=True)` | `POST /api/v1/tasks/{taskId}/submissions/{submissionId}/appeal/resolve` |
| `update_auth_settings(enabled, worker_invite_code=None, allow_member_self_publish=None)` | `PUT /api/v1/auth/settings` |
| `list_audit_logs(action=None, actor=None, limit=None, workspace_id=None)` | `GET /api/v1/audit-logs` |
| `export_audit_logs_csv(action=None, actor=None, limit=None, workspace_id=None, output_path=None)` | `GET /api/v1/audit-logs/export.csv` |
| `get_sandbox_status(workspace_id=None)` | `GET /api/v1/demo/sandbox-status` |
| `create_sandbox_session(seed_demo=None, reset_existing=None, existing_workspace_id=None)` | `POST /api/v1/demo/sandbox-session` |
| `get_payout_profile(participant_id, workspace_id=None)` | `GET /api/v1/participants/{id}/payout-profile` |
| `update_payout_profile(participant_id, payout_method="ALIPAY", ...)` | `PUT /api/v1/participants/{id}/payout-profile` |
| `get_worker_wallet(participant_id, workspace_id=None)` | `GET /api/v1/participants/{id}/wallet` |
| `create_withdrawal(participant_id, amount_cny=None, note=None, workspace_id=None)` | `POST /api/v1/withdrawals` |
| `list_withdrawals(status=None, participant_id=None, workspace_id=None)` | `GET /api/v1/withdrawals` |
| `reject_withdrawal(request_id, reason=None, note=None, processed_by=None)` | `POST /api/v1/withdrawals/{id}/reject` |
| `list_payout_gateways(workspace_id=None)` | `GET /api/v1/payout-gateways` |
| `list_payout_batches(workspace_id=None)` | `GET /api/v1/payout-batches` |
| `create_payout_batch(title, notes="", workspace_id=None, created_by=None, gateway_id=None, withdrawal_request_ids=None)` | `POST /api/v1/payout-batches` |
| `approve_payout_batch(batch_id, approved_by=None, single_admin_confirm_token=None, note=None)` | `POST /api/v1/payout-batches/{batchId}/approve` |
| `execute_payout_batch(batch_id, gateway_id=None, idempotency_key=None, ...)` | `POST /api/v1/payout-batches/{batchId}/execute` |
| `attach_payout_receipt(batch_id, receipt_media_id, notes=None, uploaded_by=None)` | `POST /api/v1/payout-batches/{batchId}/receipt` |
| `mark_payout_batch_paid(batch_id, paid_by=None, notes="")` | `POST /api/v1/payout-batches/{batchId}/mark-paid` |
| `export_payout_batch_csv(batch_id, template="STANDARD", output_path=None)` | `GET /api/v1/payout-batches/{batchId}/export.csv?template=...` |
| `download_payout_batch_csv(batch_id, output_path=None, template=None)` | `GET /api/v1/payout-batches/{batchId}/export.csv` |
| `download_dataset_zip(output_path=None, export_format="STANDARD", only_approved=False, workspace_id=None)` | `GET /api/v1/campaigns/{campaignId}/export/dataset.zip` |
| `download_payout_csv(output_path=None, campaign_id="current")` | `GET /api/v1/campaigns/{campaignId}/export/payout.csv` |

## v1.8.0 Field-to-Dataset: YOLO / Hugging Face Export & 2D Annotations

```python
from crowdos_sdk import AnnotationBox, CrowdOSClient

client = CrowdOSClient("http://127.0.0.1:8080", api_key="crdos_live_your_key", workspace_id="ws-campus")

# 1. Save normalized 2D bounding boxes ([0.0, 1.0]) on a field photo submission
client.save_annotations(
    task_id="t-100",
    submission_id="sub-1",
    annotations=[
        AnnotationBox(label="road_crack", x=0.12, y=0.24, width=0.35, height=0.28, confidence=0.96),
        {"label": "pothole", "x": 0.55, "y": 0.42, "width": 0.20, "height": 0.18},
    ],
    reviewer="qa-lead",
)

# 2. Download Ultralytics YOLOv8/v11 ZIP (images/, labels/*.txt, classes.txt, data.yaml)
client.download_dataset_zip(
    output_path="exports/campus-yolo.zip",
    export_format="YOLO",
    only_approved=True,
    workspace_id="ws-campus",
)

# 3. Download Hugging Face ImageFolder ZIP (train/, train/metadata.jsonl, README.md)
client.download_dataset_zip(
    output_path="exports/campus-hf.zip",
    export_format="HUGGINGFACE",
    only_approved=True,
)
```

## v1.8.0 Worker Appeals & Auditable Payout Batches

```python
# Worker appeals a rejected submission; reviewer upholds it and restores credibility
client.submit_appeal("t-100", "sub-2", participant_id="p-1", reason="Photo taken at north gate entrance")
client.resolve_appeal(
    "t-100",
    "sub-2",
    decision="UPHOLD",
    note="Verified GPS & EXIF timestamp",
    reviewer="admin-ops",
    restore_credibility=True,
)

# Freeze unpaid approved submissions into a locked payout batch, export CSV, then mark PAID
batch = client.create_payout_batch(
    title="2026-W52 Field Settlement",
    notes="Approved urban patrol submissions",
    workspace_id="ws-campus",
    created_by="finance-lead",
)
csv_sheet = client.download_payout_batch_csv(batch["batchId"], output_path="exports/payout-batch.csv")
print(csv_sheet.splitlines()[0])
paid_batch = client.mark_payout_batch_paid(batch["batchId"], paid_by="finance-lead", notes="Payroll cleared")
print("Batch status:", paid_batch["status"], "Total:", paid_batch["totalAmount"])
```

## Quality-Gated & Gold-Standard Example

```python
gold_task = client.create_task(
    "Calibration Reading",
    x=30.0,
    y=40.0,
    latitude=34.0321,
    longitude=108.7654,
    reward=15.0,
    min_worker_tier="VERIFIED",
    gold_standard=True,
    gold_expected_numeric=22.5,
    gold_numeric_tolerance=0.5,
    require_second_review=True,
    annotation_labels=["road_crack", "pothole"],
    form_template_id="tpl-env-noise",
)
```

## Error Handling

All HTTP `>= 400` responses raise `CrowdOSError(status_code, message, body)`:

```python
from crowdos_sdk import CrowdOSError

try:
    client.get_task("missing-task-id")
except CrowdOSError as err:
    print(err.status_code, err.message, err.body)
```

## Running Unit Tests

```bash
cd sdk/python
python -m unittest discover -s tests -v
```
