# CrowdOS Python SDK (`crowdos-sdk` v1.6.0)

Official **zero-dependency** Python 3.9+ SDK for the CrowdOS v1.6.0 REST API. Built strictly on the Python standard library (`urllib.request`, `json`, `dataclasses`, `typing`) with first-class support for scoped API keys (`X-CrowdOS-Api-Key`), multi-tenant workspaces (`X-CrowdOS-Workspace`), gold-standard tasks, worker qualification tiers, spatial polygon decomposition, and dataset/payout deliverable exports.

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

| Method | CrowdOS v1.6.0 Endpoint |
| --- | --- |
| `health()` | `GET /api/v1/system/health` |
| `get_snapshot(workspace_id=None)` | `GET /api/v1/system/snapshot` |
| `get_media_storage_status()` | `GET /api/v1/system/media-storage` |
| `list_workspaces()` | `GET /api/v1/workspaces` |
| `create_workspace(name, slug, description="")` | `POST /api/v1/workspaces` |
| `create_task(name, x, y, task_type="NUMERIC", **kwargs)` | `POST /api/v1/tasks` |
| `list_tasks(workspace_id=None)` | `GET /api/v1/tasks` |
| `get_task(task_id)` | `GET /api/v1/tasks/{taskId}` |
| `dispatch(algorithm="DefaultAlgo")` | `POST /api/v1/tasks/dispatch` |
| `register_participant(name, x=50.0, y=50.0, abilities=None, **kwargs)` | `POST /api/v1/participants` |
| `submit_data(task_id, participant_id, value, **kwargs)` | `POST /api/v1/tasks/{taskId}/submissions` |
| `decompose_polygon(name, polygon, grid_rows=2, grid_cols=2, **kwargs)` | `POST /api/v1/tasks/decompose/polygon` |
| `download_dataset_zip(output_path=None, campaign_id="current", only_approved=True)` | `GET /api/v1/campaigns/{campaignId}/export/dataset.zip` |
| `download_payout_csv(output_path=None, campaign_id="current")` | `GET /api/v1/campaigns/{campaignId}/export/payout.csv` |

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
