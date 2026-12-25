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

"""Stdlib unittest suite for CrowdOSClient using a local ThreadingHTTPServer mock."""

from __future__ import annotations

import io
import json
import sys
import tempfile
import threading
import unittest
import urllib.parse
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Dict, List, Optional

_SDK_ROOT = str(Path(__file__).resolve().parents[1])
if _SDK_ROOT not in sys.path:
    sys.path.insert(0, _SDK_ROOT)

from crowdos_sdk import (
    PAYOUT_CSV_TEMPLATES,
    PAYOUT_METHODS,
    AnnotationBox,
    CrowdOSClient,
    CrowdOSError,
    GeoPoint,
    __version__,
)


def _build_sample_zip_bytes() -> bytes:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, mode="w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("README.txt", "CrowdOS v1.8.3 dataset export\n")
        zf.writestr("manifest.jsonl", '{"taskId":"t-1","numericValue":46.5}\n')
    return buf.getvalue()


SAMPLE_ZIP_BYTES = _build_sample_zip_bytes()
SAMPLE_CSV_BYTES = "\ufeffparticipantId,displayName,totalReward\np-1,Alice,12.50\n".encode("utf-8")
SAMPLE_PAYOUT_BATCH_CSV_BYTES = (
    "\ufeffbatch_id,status,participant_id,display_name,worker_tier,approved_submissions,task_ids,total_reward_cny,created_at,paid_at\n"
    "pb-1,LOCKED,p-1,Alice,VERIFIED,2,t-100;t-101,35.00,1735000000000,\n"
).encode("utf-8")
SAMPLE_CAMPUS_HR_CSV_BYTES = (
    "\ufeffseq,recipient_name,school_or_unit,payout_method,account_number,amount_cny,task_summary,batch_id\n"
    "1,Alice,NWPU CS,BANK_CAMPUS,6222****8899,35.00,t-100;t-101,pb-1\n"
).encode("utf-8")
SAMPLE_ALIPAY_BATCH_CSV_BYTES = (
    "\ufeffout_biz_no,payee_account,payee_real_name,amount_cny,remark\n"
    "IDEM-pb-1-1,138****5678,Alice,35.00,CrowdOS Batch pb-1\n"
).encode("utf-8")
SAMPLE_AUDIT_LOGS_CSV_BYTES = (
    "\ufeffaudit_id,workspace_id,actor_user_id,actor_username,actor_role,action,target_type,target_id,summary,client_ip,created_at\n"
    "aud-1,ws-lab,u-admin,admin,ADMIN,TASK_RESTORE,TASK,t-100,Restored task t-100,127.0.0.1,1735000010000\n"
).encode("utf-8")


class _MockState:
    def __init__(self) -> None:
        self.requests: List[Dict[str, Any]] = []


class _MockCrowdOSHandler(BaseHTTPRequestHandler):
    state: _MockState

    def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
        return

    def _record_and_read_json(self) -> Optional[Dict[str, Any]]:
        length = int(self.headers.get("Content-Length", "0") or "0")
        raw = self.rfile.read(length) if length > 0 else b""
        body = json.loads(raw.decode("utf-8")) if raw else None
        parsed_url = urllib.parse.urlsplit(self.path)
        self.state.requests.append(
            {
                "method": self.command,
                "path": parsed_url.path,
                "query": urllib.parse.parse_qs(parsed_url.query),
                "api_key": self.headers.get("X-CrowdOS-Api-Key"),
                "workspace": self.headers.get("X-CrowdOS-Workspace"),
                "body": body,
            }
        )
        return body

    def _send_json(self, status: int, payload: Any) -> None:
        encoded = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(encoded)))
        self.end_headers()
        self.wfile.write(encoded)

    def _send_bytes(self, status: int, content_type: str, data: bytes) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self) -> None:
        self._record_and_read_json()
        parsed_url = urllib.parse.urlsplit(self.path)
        path = parsed_url.path

        if self.headers.get("X-CrowdOS-Api-Key") == "invalid-key":
            self._send_json(401, {"status": 401, "error": "Unauthorized", "message": "Invalid or disabled API key"})
            return

        if path == "/api/v1/system/health":
            self._send_json(200, {"status": "UP", "version": "1.8.3", "totalTasks": 2})
        elif path == "/api/v1/system/snapshot":
            self._send_json(200, {"health": {"status": "UP", "version": "1.8.3"}, "tasks": [], "participants": []})
        elif path == "/api/v1/system/media-storage":
            self._send_json(
                200,
                {
                    "storageType": "S3",
                    "endpoint": "http://minio:9000",
                    "bucket": "crowdos-media",
                    "region": "us-east-1",
                    "keyPrefix": "crowdos-media",
                    "healthy": True,
                },
            )
        elif path == "/api/v1/workspaces":
            self._send_json(
                200,
                [
                    {
                        "workspaceId": "ws-default",
                        "name": "Default Workspace",
                        "slug": "default",
                        "defaultWorkspace": True,
                        "taskCount": 2,
                        "campaignCount": 1,
                    }
                ],
            )
        elif path == "/api/v1/tasks":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(200, [{"id": "t-1", "title": "Task 1", "workspaceId": ws, "status": "READY"}])
        elif path == "/api/v1/tasks/t-1":
            self._send_json(200, {"id": "t-1", "title": "Task 1", "status": "IN_PROGRESS"})
        elif path == "/api/v1/tasks/missing":
            self._send_json(404, {"status": 404, "error": "Not Found", "message": "Task not found: missing"})
        elif path == "/api/v1/campaigns/current/export/dataset.zip":
            self._send_bytes(200, "application/zip", SAMPLE_ZIP_BYTES)
        elif path == "/api/v1/campaigns/current/export/payout.csv":
            self._send_bytes(200, "text/csv;charset=UTF-8", SAMPLE_CSV_BYTES)
        elif path == "/api/v1/payout-batches":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                200,
                [
                    {
                        "batchId": "pb-1",
                        "workspaceId": ws,
                        "title": "December Batch",
                        "status": "LOCKED",
                        "workerCount": 1,
                        "submissionCount": 2,
                        "totalAmount": 35.0,
                        "createdAt": 1735000000000,
                        "items": [
                            {
                                "participantId": "p-1",
                                "displayName": "Alice",
                                "workerTier": "VERIFIED",
                                "approvedCount": 2,
                                "taskIds": ["t-100", "t-101"],
                                "submissionIds": ["sub-1", "sub-2"],
                                "totalReward": 35.0,
                            }
                        ],
                    }
                ],
            )
        elif path == "/api/v1/payout-batches/pb-1/export.csv":
            tpl = urllib.parse.parse_qs(parsed_url.query).get("template", ["STANDARD"])[0].upper()
            if tpl == "CAMPUS_HR":
                self._send_bytes(200, "text/csv;charset=UTF-8", SAMPLE_CAMPUS_HR_CSV_BYTES)
            elif tpl == "ALIPAY_BATCH":
                self._send_bytes(200, "text/csv;charset=UTF-8", SAMPLE_ALIPAY_BATCH_CSV_BYTES)
            else:
                self._send_bytes(200, "text/csv;charset=UTF-8", SAMPLE_PAYOUT_BATCH_CSV_BYTES)
        elif path == "/api/v1/tasks/trash":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                200,
                [
                    {
                        "id": "t-100",
                        "title": "Soft Deleted Task",
                        "workspaceId": ws,
                        "status": "READY",
                        "deletedAt": 1735000003000,
                        "deletedBy": "admin",
                        "deleteReason": "accidental",
                    }
                ],
            )
        elif path == "/api/v1/audit-logs":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            q = urllib.parse.parse_qs(parsed_url.query)
            self._send_json(
                200,
                [
                    {
                        "auditId": "aud-1",
                        "workspaceId": q.get("workspaceId", [ws])[0],
                        "actorUserId": "u-admin",
                        "actorUsername": q.get("actor", ["admin"])[0],
                        "actorRole": "ADMIN",
                        "action": q.get("action", ["TASK_RESTORE"])[0],
                        "targetType": "TASK",
                        "targetId": "t-100",
                        "summary": "Restored task t-100",
                        "clientIp": "127.0.0.1",
                        "createdAt": 1735000010000,
                    }
                ],
            )
        elif path == "/api/v1/audit-logs/export.csv":
            self._send_bytes(200, "text/csv;charset=UTF-8", SAMPLE_AUDIT_LOGS_CSV_BYTES)
        elif path == "/api/v1/demo/sandbox-status":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                200,
                {
                    "autoSandbox": True,
                    "lockAuthSettings": True,
                    "sandboxTtlHours": 24,
                    "activeSandboxCount": 3,
                    "currentWorkspaceId": ws,
                    "isGuestWorkspace": ws.startswith("ws-guest-"),
                    "expiresAt": 1735086400000,
                },
            )
        elif path == "/api/v1/participants/p-1/payout-profile":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                200,
                {
                    "participantId": "p-1",
                    "workspaceId": ws,
                    "payoutMethod": "ALIPAY",
                    "accountName": "Alice",
                    "accountMasked": "138****5678",
                    "hasAccountNumber": True,
                    "bankOrSchoolUnit": "NWPU CS",
                    "qrMediaId": "m-qr-1",
                    "qrMediaUrl": "/api/v1/media/m-qr-1",
                    "configured": True,
                    "updatedAt": 1735000004000,
                },
            )
        elif path == "/api/v1/participants/p-1/wallet":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                200,
                {
                    "participantId": "p-1",
                    "workspaceId": ws,
                    "displayName": "Alice",
                    "frozenPendingReviewCny": 10.0,
                    "availableBalanceCny": 35.0,
                    "batchedPendingPayoutCny": 0.0,
                    "pendingWithdrawalCny": 0.0,
                    "paidTotalCny": 50.0,
                    "totalEarnedCny": 95.0,
                    "ledger": [{"entryId": "led-1", "status": "PAID", "amountCny": 50.0}],
                    "withdrawals": [],
                    "generatedAt": 1735000005000,
                },
            )
        elif path == "/api/v1/withdrawals":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            q = urllib.parse.parse_qs(parsed_url.query)
            self._send_json(
                200,
                [
                    {
                        "requestId": "wd-1",
                        "workspaceId": q.get("workspaceId", [ws])[0],
                        "participantId": q.get("participantId", ["p-1"])[0],
                        "amountCny": 35.0,
                        "status": q.get("status", ["PENDING"])[0],
                        "createdAt": 1735000006000,
                    }
                ],
            )
        elif path == "/api/v1/payout-gateways":
            self._send_json(
                200,
                [
                    {
                        "gatewayId": "MANUAL_OFFLINE",
                        "displayName": "Manual Offline / QR",
                        "liveMoney": False,
                        "configured": True,
                        "capabilities": {"singleLimitCny": 200.0, "dailyLimitCny": 2000.0},
                    },
                    {
                        "gatewayId": "MOCK_SANDBOX",
                        "displayName": "CrowdOS Mock Sandbox Gateway",
                        "liveMoney": False,
                        "configured": True,
                        "capabilities": {"singleLimitCny": 200.0, "dailyLimitCny": 2000.0, "requiresDualApproval": True},
                    },
                ],
            )
        else:
            self._send_json(404, {"status": 404, "error": "Not Found", "message": f"Unknown route: {path}"})

    def do_DELETE(self) -> None:
        self._record_and_read_json()
        parsed_url = urllib.parse.urlsplit(self.path)
        path = parsed_url.path
        query = urllib.parse.parse_qs(parsed_url.query)

        if path == "/api/v1/participants/p-1":
            purged = query.get("purgeProfile", ["false"])[0].lower() == "true"
            self._send_json(
                200,
                {
                    "deleted": True,
                    "participantId": "p-1",
                    "purgedProfile": purged,
                    "releasedTaskIds": ["t-100"],
                    "removedEdgeCount": 1,
                },
            )
        elif path == "/api/v1/tasks/t-100":
            self._send_json(
                200,
                {
                    "taskId": "t-100",
                    "deleted": True,
                    "softDeleted": True,
                    "deletedAt": 1735000003000,
                    "deletedBy": "admin",
                    "deleteReason": query.get("reason", [""])[0],
                },
            )
        elif path == "/api/v1/tasks/t-100/purge":
            self._send_json(200, {"taskId": "t-100", "purged": True})
        else:
            self._send_json(404, {"status": 404, "error": "Not Found", "message": f"Unknown route: {path}"})

    def do_PUT(self) -> None:
        body = self._record_and_read_json() or {}
        path = urllib.parse.urlsplit(self.path).path

        if path == "/api/v1/tasks/t-100/submissions/sub-1/annotations":
            self._send_json(
                200,
                {
                    "submissionId": "sub-1",
                    "taskId": "t-100",
                    "participantId": "p-1",
                    "annotations": body.get("annotations", []),
                    "reviewedBy": body.get("reviewer"),
                },
            )
        elif path == "/api/v1/tasks/t-100":
            self._send_json(200, {"id": "t-100", "status": "READY", **body})
        elif path == "/api/v1/auth/settings":
            self._send_json(
                200,
                {
                    "enabled": bool(body.get("enabled")),
                    "authenticated": True,
                    "headerName": "X-CrowdOS-Passcode",
                    "queryParamName": "passcode",
                    "authMode": "RBAC_JWT" if body.get("enabled") else "DISABLED",
                    "allowMemberSelfPublish": bool(body.get("allowMemberSelfPublish", True)),
                },
            )
        elif path == "/api/v1/participants/p-1/payout-profile":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                200,
                {
                    "participantId": "p-1",
                    "workspaceId": body.get("workspaceId", ws),
                    "payoutMethod": body.get("payoutMethod", "ALIPAY"),
                    "accountName": body.get("accountName"),
                    "accountMasked": "138****5678",
                    "hasAccountNumber": bool(body.get("accountNumber")),
                    "bankOrSchoolUnit": body.get("bankOrSchoolUnit"),
                    "qrMediaId": body.get("qrMediaId"),
                    "qrMediaUrl": f"/api/v1/media/{body['qrMediaId']}" if body.get("qrMediaId") else None,
                    "configured": True,
                    "updatedAt": 1735000004500,
                },
            )
        else:
            self._send_json(404, {"status": 404, "error": "Not Found", "message": f"Unknown route: {path}"})

    def do_POST(self) -> None:
        body = self._record_and_read_json() or {}
        path = urllib.parse.urlsplit(self.path).path

        if path == "/api/v1/workspaces":
            self._send_json(
                201,
                {
                    "workspaceId": "ws-campus",
                    "name": body.get("name"),
                    "slug": body.get("slug"),
                    "description": body.get("description", ""),
                    "defaultWorkspace": False,
                },
            )
        elif path == "/api/v1/tasks":
            self._send_json(201, {"id": "t-100", "status": "READY", **body})
        elif path == "/api/v1/tasks/dispatch":
            self._send_json(
                200,
                {
                    "algorithm": body.get("algorithm", "DefaultAlgo"),
                    "dispatchedTaskCount": 1,
                    "totalAssignedWorkers": 1,
                    "edges": [{"taskId": "t-100", "participantId": "p-1"}],
                },
            )
        elif path == "/api/v1/participants":
            self._send_json(201, {"id": "p-1", "status": "ONLINE", **body})
        elif path == "/api/v1/tasks/t-100/submissions":
            self._send_json(201, {"taskSubmissionCount": 1, "autoEvaluated": False, "submission": body})
        elif path == "/api/v1/tasks/t-100/submissions/sub-1/appeal":
            self._send_json(
                200,
                {
                    "submissionId": "sub-1",
                    "taskId": "t-100",
                    "participantId": body.get("participantId"),
                    "reviewStatus": "REJECTED",
                    "appealStatus": "PENDING",
                    "appealReason": body.get("reason"),
                    "appealedAt": 1735000001000,
                },
            )
        elif path == "/api/v1/tasks/t-100/submissions/sub-1/appeal/resolve":
            upheld = body.get("decision") == "UPHOLD"
            self._send_json(
                200,
                {
                    "submissionId": "sub-1",
                    "taskId": "t-100",
                    "participantId": "p-1",
                    "reviewStatus": "APPROVED" if upheld else "REJECTED",
                    "appealStatus": "UPHELD" if upheld else "DENIED",
                    "appealResolutionNote": body.get("note", ""),
                    "appealResolvedBy": body.get("reviewer"),
                    "appealResolvedAt": 1735000002000,
                },
            )
        elif path == "/api/v1/payout-batches":
            self._send_json(
                201,
                {
                    "batchId": "pb-1",
                    "workspaceId": body.get("workspaceId", "ws-default"),
                    "title": body.get("title"),
                    "notes": body.get("notes", ""),
                    "createdBy": body.get("createdBy"),
                    "status": "LOCKED",
                    "workerCount": 1,
                    "submissionCount": 2,
                    "totalAmount": 35.0,
                    "createdAt": 1735000000000,
                    "items": [],
                },
            )
        elif path == "/api/v1/payout-batches/pb-1/mark-paid":
            self._send_json(
                200,
                {
                    "batchId": "pb-1",
                    "workspaceId": "ws-lab",
                    "title": "December Batch",
                    "status": "PAID",
                    "paidBy": body.get("paidBy"),
                    "notes": body.get("notes", ""),
                    "paidAt": 1735000005000,
                    "workerCount": 1,
                    "submissionCount": 2,
                    "totalAmount": 35.0,
                    "items": [],
                },
            )
        elif path == "/api/v1/tasks/decompose/polygon":
            self._send_json(
                201,
                {
                    "group": {"groupId": "grp-1", "name": body.get("title"), "totalTasks": 4},
                    "createdTasks": [{"id": "t-p1"}, {"id": "t-p2"}],
                },
            )
        elif path == "/api/v1/tasks/batch":
            self._send_json(
                200,
                {
                    "action": body.get("action", "CLOSE"),
                    "requestedCount": len(body.get("taskIds", [])),
                    "succeededCount": 1,
                    "failedTaskIds": ["t-missing"],
                    "message": "Batch completed",
                },
            )
        elif path == "/api/v1/demo/seed":
            self._send_json(
                200,
                {
                    "workerCount": 2,
                    "taskCount": 2,
                    "submissionCount": 1,
                    "message": "Seeded demo scene",
                    "snapshot": {"health": {"status": "UP", "version": "1.8.2"}, "tasks": [], "participants": []},
                },
            )
        elif path == "/api/v1/demo/clear":
            self._send_json(
                200,
                {
                    "removedParticipants": 2 if body.get("clearVirtualOnly") else 4,
                    "removedTasks": 0 if body.get("clearVirtualOnly") else 2,
                    "message": "Cleared demo data",
                    "snapshot": {"health": {"status": "UP", "version": "1.8.3"}, "tasks": [], "participants": []},
                },
            )
        elif path == "/api/v1/tasks/t-100/restore":
            self._send_json(200, {"id": "t-100", "title": "Soft Deleted Task", "status": "READY", "deletedAt": None})
        elif path == "/api/v1/demo/sandbox-session":
            self._send_json(
                200,
                {
                    "workspaceId": body.get("existingWorkspaceId") or "ws-guest-1a2b3c4d",
                    "name": "Guest Sandbox",
                    "createdAt": 1735000000000,
                    "expiresAt": 1735086400000,
                    "ttlHours": 24,
                    "seeded": bool(body.get("seedDemo", True)),
                    "autoSandbox": True,
                    "lockAuthSettings": True,
                    "invitePath": "/?workspace=ws-guest-1a2b3c4d",
                    "message": "Sandbox created",
                },
            )
        elif path == "/api/v1/withdrawals":
            ws = self.headers.get("X-CrowdOS-Workspace", "ws-default")
            self._send_json(
                201,
                {
                    "requestId": "wd-1",
                    "workspaceId": body.get("workspaceId", ws),
                    "participantId": body.get("participantId"),
                    "amountCny": body.get("amountCny", 35.0),
                    "status": "PENDING",
                    "note": body.get("note", ""),
                    "createdAt": 1735000006000,
                },
            )
        elif path == "/api/v1/withdrawals/wd-1/reject":
            self._send_json(
                200,
                {
                    "requestId": "wd-1",
                    "participantId": "p-1",
                    "amountCny": 35.0,
                    "status": "REJECTED",
                    "note": body.get("reason") or body.get("note") or "",
                    "processedBy": body.get("processedBy"),
                    "processedAt": 1735000007000,
                },
            )
        elif path == "/api/v1/payout-batches/pb-1/approve":
            self._send_json(
                200,
                {
                    "batchId": "pb-1",
                    "workspaceId": "ws-lab",
                    "title": "December Batch",
                    "status": "APPROVED_FOR_PAYOUT",
                    "approvedBy": body.get("approvedBy"),
                    "approvedAt": 1735000008000,
                    "workerCount": 1,
                    "submissionCount": 2,
                    "totalAmount": 35.0,
                    "items": [],
                },
            )
        elif path == "/api/v1/payout-batches/pb-1/execute":
            self._send_json(
                200,
                {
                    "batchId": "pb-1",
                    "workspaceId": "ws-lab",
                    "title": "December Batch",
                    "status": "PAID",
                    "gatewayId": body.get("gatewayId", "MOCK_SANDBOX"),
                    "idempotencyKey": body.get("idempotencyKey", "IDEM-pb-1"),
                    "gatewayTxId": "SBX-TX-ABCDEF12345678",
                    "idempotentReplay": False,
                    "statusTransitions": ["APPROVED_FOR_PAYOUT", "PROCESSING", "PAID"],
                    "workerCount": 1,
                    "submissionCount": 2,
                    "totalAmount": 35.0,
                    "items": [],
                },
            )
        elif path == "/api/v1/payout-batches/pb-1/receipt":
            self._send_json(
                200,
                {
                    "batchId": "pb-1",
                    "workspaceId": "ws-lab",
                    "title": "December Batch",
                    "status": "PAID",
                    "receiptMediaId": body.get("receiptMediaId"),
                    "receiptMediaUrl": f"/api/v1/media/{body.get('receiptMediaId')}",
                    "workerCount": 1,
                    "submissionCount": 2,
                    "totalAmount": 35.0,
                    "items": [],
                },
            )
        else:
            self._send_json(404, {"status": 404, "error": "Not Found", "message": f"Unknown route: {path}"})


class CrowdOSClientTest(unittest.TestCase):
    server: ThreadingHTTPServer
    thread: threading.Thread
    state: _MockState
    base_url: str

    @classmethod
    def setUpClass(cls) -> None:
        cls.state = _MockState()

        class BoundHandler(_MockCrowdOSHandler):
            state = cls.state

        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), BoundHandler)
        host, port = cls.server.server_address
        cls.base_url = f"http://{host}:{port}"
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=5)

    def setUp(self) -> None:
        self.state.requests.clear()
        self.client = CrowdOSClient(
            base_url=self.base_url,
            api_key="crdos_live_test_secret",
            workspace_id="ws-lab",
            timeout=5.0,
        )

    def test_headers_and_system_endpoints(self) -> None:
        self.assertEqual(__version__, "1.8.3")
        self.assertEqual(PAYOUT_CSV_TEMPLATES, ("STANDARD", "CAMPUS_HR", "ALIPAY_BATCH"))
        self.assertEqual(PAYOUT_METHODS, ("ALIPAY", "WECHAT_QR", "BANK_CAMPUS", "CUSTOM"))

        health = self.client.health()
        self.assertEqual(health["version"], "1.8.3")
        self.assertEqual(self.state.requests[-1]["api_key"], "crdos_live_test_secret")
        self.assertEqual(self.state.requests[-1]["workspace"], "ws-lab")

        snapshot = self.client.get_snapshot()
        self.assertEqual(snapshot["health"]["status"], "UP")

        storage = self.client.get_media_storage_status()
        self.assertEqual(storage["storageType"], "S3")
        self.assertTrue(storage["healthy"])

    def test_omits_api_key_header_when_unset(self) -> None:
        anon = CrowdOSClient(base_url=self.base_url)
        anon.health()
        rec = self.state.requests[-1]
        self.assertIsNone(rec["api_key"])
        self.assertEqual(rec["workspace"], "ws-default")

    def test_workspaces_crud(self) -> None:
        workspaces = self.client.list_workspaces()
        self.assertEqual(workspaces[0]["workspaceId"], "ws-default")

        created = self.client.create_workspace("Campus Patrol", "campus-patrol", "NWPU noise study")
        self.assertEqual(created["workspaceId"], "ws-campus")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {"name": "Campus Patrol", "slug": "campus-patrol", "description": "NWPU noise study"},
        )

    def test_create_list_get_and_dispatch_tasks(self) -> None:
        created = self.client.create_task(
            "Gold Calibration",
            x=25.5,
            y=64.0,
            task_type="NUMERIC",
            latitude=34.0321,
            longitude=108.7654,
            reward=18.5,
            min_worker_tier="VERIFIED",
            gold_standard=True,
            gold_expected_numeric=22.5,
            gold_expected_category="QUIET",
            required_abilities=["noise", "gps"],
            form_template_id="tpl-noise",
            workspace_id="ws-custom",
        )
        self.assertEqual(created["id"], "t-100")
        req = self.state.requests[-1]
        self.assertEqual(req["workspace"], "ws-custom")
        self.assertEqual(req["body"]["title"], "Gold Calibration")
        self.assertEqual(req["body"]["rewardPool"], 18.5)
        self.assertEqual(req["body"]["minWorkerTier"], "VERIFIED")
        self.assertTrue(req["body"]["goldStandard"])
        self.assertEqual(req["body"]["goldExpectedNumeric"], 22.5)
        self.assertEqual(req["body"]["goldExpectedCategory"], "QUIET")
        self.assertEqual(req["body"]["requiredSkills"], ["noise", "gps"])
        self.assertEqual(req["body"]["formTemplateId"], "tpl-noise")
        self.assertEqual(req["body"]["workspaceId"], "ws-custom")

        listed = self.client.list_tasks(workspace_id="ws-override")
        self.assertEqual(listed[0]["workspaceId"], "ws-override")
        self.assertEqual(self.state.requests[-1]["query"], {"workspaceId": ["ws-override"]})
        self.assertEqual(self.state.requests[-1]["workspace"], "ws-override")

        fetched = self.client.get_task("t-1")
        self.assertEqual(fetched["status"], "IN_PROGRESS")

        dispatched = self.client.dispatch(algorithm="PTAP")
        self.assertEqual(dispatched["algorithm"], "PTAP")
        self.assertEqual(self.state.requests[-1]["body"], {"algorithm": "PTAP"})

    def test_participant_submission_and_polygon_decomposition(self) -> None:
        worker = self.client.register_participant("Alice", x=45.0, y=55.0, abilities=["camera", "noise"])
        self.assertEqual(worker["id"], "p-1")
        self.assertEqual(self.state.requests[-1]["body"]["skills"], ["camera", "noise"])

        num_ack = self.client.submit_data("t-100", "p-1", 46.5, sensor_readings={"ambientNoiseDb": 46.5})
        self.assertEqual(num_ack["submission"]["numericValue"], 46.5)
        self.assertEqual(num_ack["submission"]["sensorReadings"], {"ambientNoiseDb": 46.5})

        cat_ack = self.client.submit_data("t-100", "p-1", "CLEAR")
        self.assertEqual(cat_ack["submission"]["categoryValue"], "CLEAR")
        self.assertEqual(cat_ack["submission"]["payload"], "CLEAR")

        poly_resp = self.client.decompose_polygon(
            "South Lawn Grid",
            polygon=[
                GeoPoint(34.030, 108.760),
                {"lat": 34.030, "lng": 108.770},
                (34.035, 108.770),
                [34.035, 108.760],
            ],
            grid_rows=2,
            grid_cols=3,
            reward_per_task=10.0,
        )
        self.assertEqual(poly_resp["group"]["groupId"], "grp-1")
        poly_body = self.state.requests[-1]["body"]
        self.assertEqual(poly_body["title"], "South Lawn Grid")
        self.assertEqual(poly_body["gridRows"], 2)
        self.assertEqual(poly_body["gridCols"], 3)
        self.assertEqual(poly_body["rewardPerTask"], 10.0)
        self.assertEqual(len(poly_body["vertices"]), 4)
        self.assertEqual(poly_body["vertices"][0], {"lat": 34.03, "lng": 108.76})

    def test_binary_zip_and_payout_csv_downloads(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_dir:
            zip_out = Path(tmp_dir) / "exports" / "dataset.zip"
            zip_bytes = self.client.download_dataset_zip(output_path=zip_out)
            self.assertEqual(zip_bytes, SAMPLE_ZIP_BYTES)
            self.assertTrue(zip_out.exists())
            with zipfile.ZipFile(zip_out, "r") as zf:
                self.assertIn("README.txt", zf.namelist())
                self.assertIn("manifest.jsonl", zf.namelist())

            csv_out = Path(tmp_dir) / "exports" / "payout.csv"
            csv_text = self.client.download_payout_csv(output_path=csv_out)
            self.assertIn("participantId,displayName,totalReward", csv_text)
            self.assertIn("p-1,Alice,12.50", csv_text)
            self.assertEqual(csv_out.read_bytes(), SAMPLE_CSV_BYTES)

    def test_v18_multiformat_dataset_export_query_params(self) -> None:
        # Backwards-compatible 0-arg default call
        default_bytes = self.client.download_dataset_zip()
        self.assertEqual(default_bytes, SAMPLE_ZIP_BYTES)
        default_req = self.state.requests[-1]
        self.assertEqual(default_req["query"], {"format": ["STANDARD"], "onlyApproved": ["false"]})
        self.assertEqual(default_req["workspace"], "ws-lab")

        # YOLO export with onlyApproved=true and workspace override
        with tempfile.TemporaryDirectory() as tmp_dir:
            yolo_out = Path(tmp_dir) / "yolo.zip"
            yolo_bytes = self.client.download_dataset_zip(
                output_path=yolo_out,
                export_format="YOLO",
                only_approved=True,
                workspace_id="ws-vision",
            )
            self.assertEqual(yolo_bytes, SAMPLE_ZIP_BYTES)
            self.assertTrue(yolo_out.exists())
            yolo_req = self.state.requests[-1]
            self.assertEqual(
                yolo_req["query"],
                {
                    "format": ["YOLO"],
                    "onlyApproved": ["true"],
                    "workspaceId": ["ws-vision"],
                },
            )
            self.assertEqual(yolo_req["workspace"], "ws-vision")

    def test_v18_annotations_and_worker_appeals(self) -> None:
        annotated = self.client.save_annotations(
            "t-100",
            "sub-1",
            [
                AnnotationBox(id="box-1", label="road_crack", x=0.1, y=0.2, width=0.3, height=0.4, confidence=0.95),
                {"label": "pothole", "x": 0.5, "y": 0.5, "width": 0.2, "height": 0.25},
            ],
            reviewer="reviewer-alice",
        )
        self.assertEqual(len(annotated["annotations"]), 2)
        ann_req = self.state.requests[-1]
        self.assertEqual(ann_req["method"], "PUT")
        self.assertEqual(ann_req["path"], "/api/v1/tasks/t-100/submissions/sub-1/annotations")
        self.assertEqual(ann_req["body"]["reviewer"], "reviewer-alice")
        self.assertEqual(ann_req["body"]["annotations"][0]["label"], "road_crack")
        self.assertEqual(ann_req["body"]["annotations"][1]["label"], "pothole")

        appealed = self.client.submit_appeal(
            "t-100",
            "sub-1",
            participant_id="p-1",
            reason="GPS drift was within 5 meters of campus gate",
        )
        self.assertEqual(appealed["appealStatus"], "PENDING")
        appeal_req = self.state.requests[-1]
        self.assertEqual(appeal_req["method"], "POST")
        self.assertEqual(appeal_req["path"], "/api/v1/tasks/t-100/submissions/sub-1/appeal")
        self.assertEqual(
            appeal_req["body"],
            {
                "participantId": "p-1",
                "reason": "GPS drift was within 5 meters of campus gate",
            },
        )

        resolved = self.client.resolve_appeal(
            "t-100",
            "sub-1",
            decision="UPHOLD",
            note="Verified EXIF coordinates on manual check",
            reviewer="admin-bob",
            restore_credibility=True,
        )
        self.assertEqual(resolved["appealStatus"], "UPHELD")
        self.assertEqual(resolved["reviewStatus"], "APPROVED")
        resolve_req = self.state.requests[-1]
        self.assertEqual(resolve_req["method"], "POST")
        self.assertEqual(resolve_req["path"], "/api/v1/tasks/t-100/submissions/sub-1/appeal/resolve")
        self.assertEqual(
            resolve_req["body"],
            {
                "decision": "UPHOLD",
                "note": "Verified EXIF coordinates on manual check",
                "reviewer": "admin-bob",
                "restoreCredibility": True,
            },
        )

    def test_v18_payout_batches_and_csv_export(self) -> None:
        created = self.client.create_payout_batch(
            title="December Field Settlement",
            notes="Verified approved tasks",
            workspace_id="ws-finance",
            created_by="admin-bob",
        )
        self.assertEqual(created["batchId"], "pb-1")
        self.assertEqual(created["status"], "LOCKED")
        create_req = self.state.requests[-1]
        self.assertEqual(create_req["method"], "POST")
        self.assertEqual(create_req["path"], "/api/v1/payout-batches")
        self.assertEqual(create_req["workspace"], "ws-finance")
        self.assertEqual(
            create_req["body"],
            {
                "title": "December Field Settlement",
                "notes": "Verified approved tasks",
                "workspaceId": "ws-finance",
                "createdBy": "admin-bob",
            },
        )

        listed = self.client.list_payout_batches(workspace_id="ws-finance")
        self.assertEqual(len(listed), 1)
        self.assertEqual(listed[0]["batchId"], "pb-1")
        list_req = self.state.requests[-1]
        self.assertEqual(list_req["query"], {"workspaceId": ["ws-finance"]})
        self.assertEqual(list_req["workspace"], "ws-finance")

        with tempfile.TemporaryDirectory() as tmp_dir:
            batch_csv_out = Path(tmp_dir) / "exports" / "pb-1.csv"
            batch_csv = self.client.download_payout_batch_csv("pb-1", output_path=batch_csv_out)
            self.assertTrue(batch_csv.startswith("batch_id,status,participant_id"))
            self.assertIn("pb-1,LOCKED,p-1,Alice,VERIFIED", batch_csv)
            self.assertEqual(batch_csv_out.read_bytes(), SAMPLE_PAYOUT_BATCH_CSV_BYTES)
            self.assertEqual(self.state.requests[-1]["path"], "/api/v1/payout-batches/pb-1/export.csv")

        paid = self.client.mark_payout_batch_paid(
            "pb-1",
            paid_by="finance-ops",
            notes="Transferred via campus payroll",
        )
        self.assertEqual(paid["status"], "PAID")
        self.assertEqual(paid["paidBy"], "finance-ops")
        paid_req = self.state.requests[-1]
        self.assertEqual(paid_req["method"], "POST")
        self.assertEqual(paid_req["path"], "/api/v1/payout-batches/pb-1/mark-paid")
        self.assertEqual(
            paid_req["body"],
            {"paidBy": "finance-ops", "notes": "Transferred via campus payroll"},
        )

    def test_error_handling_raises_crowdos_error(self) -> None:
        with self.assertRaises(CrowdOSError) as ctx_404:
            self.client.get_task("missing")
        self.assertEqual(ctx_404.exception.status_code, 404)
        self.assertIn("Task not found", ctx_404.exception.message)
        self.assertEqual(ctx_404.exception.body["error"], "Not Found")

        bad_client = CrowdOSClient(base_url=self.base_url, api_key="invalid-key")
        with self.assertRaises(CrowdOSError) as ctx_401:
            bad_client.health()
        self.assertEqual(ctx_401.exception.status_code, 401)
        self.assertIn("Invalid or disabled API key", ctx_401.exception.message)

    def test_v182_eviction_edit_batch_rbac_and_demo_endpoints(self) -> None:
        evicted = self.client.delete_participant("p-1", purge_profile=True)
        self.assertTrue(evicted["deleted"])
        self.assertEqual(evicted["participantId"], "p-1")
        self.assertTrue(evicted["purgedProfile"])
        self.assertEqual(evicted["releasedTaskIds"], ["t-100"])
        evict_req = self.state.requests[-1]
        self.assertEqual(evict_req["method"], "DELETE")
        self.assertEqual(evict_req["path"], "/api/v1/participants/p-1")
        self.assertEqual(evict_req["query"], {"purgeProfile": ["true"]})

        edited = self.client.update_task(
            "t-100",
            title="Refined Task",
            reward=65.0,
            sla_minutes=60,
            open_for_claim=False,
            require_second_review=True,
            required_abilities=["photo", "gps"],
        )
        self.assertEqual(edited["title"], "Refined Task")
        edit_req = self.state.requests[-1]
        self.assertEqual(edit_req["method"], "PUT")
        self.assertEqual(edit_req["path"], "/api/v1/tasks/t-100")
        self.assertEqual(edit_req["body"]["rewardPool"], 65.0)
        self.assertEqual(edit_req["body"]["slaMinutes"], 60)
        self.assertEqual(edit_req["body"]["requiredSkills"], ["photo", "gps"])

        batch = self.client.batch_task_action(
            "CLOSE",
            ["t-100", "t-missing"],
            close_reason="Shift ended",
        )
        self.assertEqual(batch["action"], "CLOSE")
        self.assertEqual(batch["succeededCount"], 1)
        self.assertEqual(batch["failedTaskIds"], ["t-missing"])
        batch_req = self.state.requests[-1]
        self.assertEqual(batch_req["method"], "POST")
        self.assertEqual(batch_req["path"], "/api/v1/tasks/batch")
        self.assertEqual(
            batch_req["body"],
            {"action": "CLOSE", "taskIds": ["t-100", "t-missing"], "closeReason": "Shift ended"},
        )

        auth_status = self.client.update_auth_settings(True, worker_invite_code="NWPU2026")
        self.assertTrue(auth_status["enabled"])
        auth_req = self.state.requests[-1]
        self.assertEqual(auth_req["method"], "PUT")
        self.assertEqual(auth_req["path"], "/api/v1/auth/settings")
        self.assertEqual(auth_req["body"], {"enabled": True, "workerInviteCode": "NWPU2026"})

        seeded = self.client.seed_demo_scene()
        self.assertEqual(seeded["workerCount"], 2)
        self.assertEqual(seeded["taskCount"], 2)
        self.assertEqual(seeded["submissionCount"], 1)
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/demo/seed")

        cleared_virtual = self.client.clear_demo_data(clear_virtual_only=True)
        self.assertEqual(cleared_virtual["removedParticipants"], 2)
        self.assertEqual(cleared_virtual["removedTasks"], 0)
        self.assertEqual(
            self.state.requests[-1]["body"],
            {"clearVirtualOnly": True, "clearAll": False},
        )

        cleared_all = self.client.clear_demo_data()
        self.assertEqual(cleared_all["removedParticipants"], 4)
        self.assertEqual(cleared_all["removedTasks"], 2)
        self.assertEqual(
            self.state.requests[-1]["body"],
            {"clearVirtualOnly": False, "clearAll": True},
        )

    def test_v183_m15_governance_trash_audit_and_sandbox(self) -> None:
        # Bilateral allow_member_self_publish in update_auth_settings
        auth_status = self.client.update_auth_settings(
            True,
            worker_invite_code="NWPU2026",
            allow_member_self_publish=True,
        )
        self.assertTrue(auth_status["enabled"])
        self.assertTrue(auth_status["allowMemberSelfPublish"])
        self.assertEqual(
            self.state.requests[-1]["body"],
            {
                "enabled": True,
                "workerInviteCode": "NWPU2026",
                "allowMemberSelfPublish": True,
            },
        )

        # Soft-delete -> Recycle Bin -> Restore -> Permanent Purge
        soft_del = self.client.delete_task("t-100", force=True, reason="cleanup test")
        self.assertTrue(soft_del["deleted"])
        self.assertTrue(soft_del["softDeleted"])
        self.assertEqual(self.state.requests[-1]["method"], "DELETE")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/tasks/t-100")
        self.assertEqual(
            self.state.requests[-1]["query"],
            {"force": ["true"], "reason": ["cleanup test"]},
        )

        trash = self.client.list_task_trash(workspace_id="ws-gov")
        self.assertEqual(len(trash), 1)
        self.assertEqual(trash[0]["id"], "t-100")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/tasks/trash")
        self.assertEqual(self.state.requests[-1]["query"], {"workspaceId": ["ws-gov"]})
        self.assertEqual(self.state.requests[-1]["workspace"], "ws-gov")

        restored = self.client.restore_task("t-100")
        self.assertEqual(restored["id"], "t-100")
        self.assertIsNone(restored["deletedAt"])
        self.assertEqual(self.state.requests[-1]["method"], "POST")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/tasks/t-100/restore")

        purged = self.client.purge_task("t-100")
        self.assertTrue(purged["purged"])
        self.assertEqual(self.state.requests[-1]["method"], "DELETE")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/tasks/t-100/purge")

        # Audit logs list + UTF-8 BOM CSV export
        logs = self.client.list_audit_logs(
            action="TASK_RESTORE",
            actor="admin",
            limit=50,
            workspace_id="ws-gov",
        )
        self.assertEqual(len(logs), 1)
        self.assertEqual(logs[0]["auditId"], "aud-1")
        self.assertEqual(logs[0]["action"], "TASK_RESTORE")
        self.assertEqual(
            self.state.requests[-1]["query"],
            {
                "action": ["TASK_RESTORE"],
                "actor": ["admin"],
                "limit": ["50"],
                "workspaceId": ["ws-gov"],
            },
        )

        with tempfile.TemporaryDirectory() as tmp_dir:
            csv_path = Path(tmp_dir) / "audit" / "logs.csv"
            csv_text = self.client.export_audit_logs_csv(
                action="TASK_RESTORE",
                actor="admin",
                limit=200,
                workspace_id="ws-gov",
                output_path=csv_path,
            )
            self.assertTrue(csv_text.startswith("audit_id,workspace_id,actor_user_id"))
            self.assertIn("TASK_RESTORE", csv_text)
            raw_saved = csv_path.read_bytes()
            self.assertTrue(raw_saved.startswith(b"\xef\xbb\xbf"))
            self.assertEqual(raw_saved, SAMPLE_AUDIT_LOGS_CSV_BYTES)
            self.assertEqual(self.state.requests[-1]["path"], "/api/v1/audit-logs/export.csv")

        # Auto-Sandbox status + session
        sbx_status = self.client.get_sandbox_status(workspace_id="ws-guest-1a2b3c4d")
        self.assertTrue(sbx_status["autoSandbox"])
        self.assertTrue(sbx_status["lockAuthSettings"])
        self.assertTrue(sbx_status["isGuestWorkspace"])
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/demo/sandbox-status")
        self.assertEqual(
            self.state.requests[-1]["query"],
            {"workspaceId": ["ws-guest-1a2b3c4d"]},
        )

        sbx_session = self.client.create_sandbox_session(
            seed_demo=True,
            reset_existing=False,
            existing_workspace_id="ws-guest-1a2b3c4d",
        )
        self.assertEqual(sbx_session["workspaceId"], "ws-guest-1a2b3c4d")
        self.assertTrue(sbx_session["seeded"])
        self.assertEqual(self.state.requests[-1]["method"], "POST")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/demo/sandbox-session")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {
                "seedDemo": True,
                "resetExisting": False,
                "existingWorkspaceId": "ws-guest-1a2b3c4d",
            },
        )

    def test_v183_m16_wallet_withdrawals_gateways_and_payout_templates(self) -> None:
        # Update & fetch encrypted payout profile
        updated_profile = self.client.update_payout_profile(
            "p-1",
            payout_method="ALIPAY",
            account_name="Alice",
            account_number="13800135678",
            bank_or_school_unit="NWPU CS",
            qr_media_id="m-qr-1",
        )
        self.assertEqual(updated_profile["accountMasked"], "138****5678")
        self.assertTrue(updated_profile["configured"])
        self.assertEqual(self.state.requests[-1]["method"], "PUT")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/participants/p-1/payout-profile")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {
                "payoutMethod": "ALIPAY",
                "accountName": "Alice",
                "accountNumber": "13800135678",
                "bankOrSchoolUnit": "NWPU CS",
                "qrMediaId": "m-qr-1",
            },
        )

        fetched_profile = self.client.get_payout_profile("p-1")
        self.assertEqual(fetched_profile["qrMediaUrl"], "/api/v1/media/m-qr-1")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/participants/p-1/payout-profile")

        # Worker electronic wallet
        wallet = self.client.get_worker_wallet("p-1")
        self.assertEqual(wallet["availableBalanceCny"], 35.0)
        self.assertEqual(wallet["paidTotalCny"], 50.0)
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/participants/p-1/wallet")

        # Withdrawal lifecycle: create -> list -> reject
        wd = self.client.create_withdrawal("p-1", amount_cny=35.0, note="Weekly settlement")
        self.assertEqual(wd["requestId"], "wd-1")
        self.assertEqual(wd["status"], "PENDING")
        self.assertEqual(self.state.requests[-1]["method"], "POST")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/withdrawals")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {"participantId": "p-1", "amountCny": 35.0, "note": "Weekly settlement"},
        )

        wds = self.client.list_withdrawals(status="PENDING", participant_id="p-1", workspace_id="ws-fin")
        self.assertEqual(len(wds), 1)
        self.assertEqual(wds[0]["status"], "PENDING")
        self.assertEqual(
            self.state.requests[-1]["query"],
            {"status": ["PENDING"], "participantId": ["p-1"], "workspaceId": ["ws-fin"]},
        )

        rejected = self.client.reject_withdrawal(
            "wd-1",
            reason="Blurry QR",
            note="Please re-upload",
            processed_by="admin-bob",
        )
        self.assertEqual(rejected["status"], "REJECTED")
        self.assertEqual(rejected["processedBy"], "admin-bob")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/withdrawals/wd-1/reject")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {"reason": "Blurry QR", "note": "Please re-upload", "processedBy": "admin-bob"},
        )

        # SPI gateways discovery
        gateways = self.client.list_payout_gateways()
        self.assertEqual(len(gateways), 2)
        self.assertEqual(gateways[1]["gatewayId"], "MOCK_SANDBOX")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/payout-gateways")

        # Approve -> Execute (MOCK_SANDBOX) -> Attach Receipt -> Export 3 CSV templates
        approved = self.client.approve_payout_batch(
            "pb-1",
            approved_by="admin-second",
            single_admin_confirm_token="CONFIRM_SINGLE_ADMIN:pb-1",
            note="Checked finance sheet",
        )
        self.assertEqual(approved["status"], "APPROVED_FOR_PAYOUT")
        self.assertEqual(approved["approvedBy"], "admin-second")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/payout-batches/pb-1/approve")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {
                "approvedBy": "admin-second",
                "singleAdminConfirmToken": "CONFIRM_SINGLE_ADMIN:pb-1",
                "note": "Checked finance sheet",
            },
        )

        executed = self.client.execute_payout_batch(
            "pb-1",
            gateway_id="MOCK_SANDBOX",
            idempotency_key="IDEM-pb-1",
            executed_by="admin-second",
            notes="Sandbox payout run",
        )
        self.assertEqual(executed["status"], "PAID")
        self.assertEqual(executed["gatewayId"], "MOCK_SANDBOX")
        self.assertEqual(executed["gatewayTxId"], "SBX-TX-ABCDEF12345678")
        self.assertFalse(executed["idempotentReplay"])
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/payout-batches/pb-1/execute")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {
                "gatewayId": "MOCK_SANDBOX",
                "idempotencyKey": "IDEM-pb-1",
                "executedBy": "admin-second",
                "notes": "Sandbox payout run",
            },
        )

        receipt = self.client.attach_payout_receipt(
            "pb-1",
            receipt_media_id="m-receipt-99",
            notes="Bank slip attached",
            uploaded_by="admin-bob",
        )
        self.assertEqual(receipt["receiptMediaId"], "m-receipt-99")
        self.assertEqual(receipt["receiptMediaUrl"], "/api/v1/media/m-receipt-99")
        self.assertEqual(self.state.requests[-1]["path"], "/api/v1/payout-batches/pb-1/receipt")
        self.assertEqual(
            self.state.requests[-1]["body"],
            {
                "receiptMediaId": "m-receipt-99",
                "notes": "Bank slip attached",
                "uploadedBy": "admin-bob",
            },
        )

        with tempfile.TemporaryDirectory() as tmp_dir:
            hr_path = Path(tmp_dir) / "campus_hr.csv"
            hr_csv = self.client.export_payout_batch_csv("pb-1", template="CAMPUS_HR", output_path=hr_path)
            self.assertIn("school_or_unit", hr_csv)
            self.assertTrue(hr_path.read_bytes().startswith(b"\xef\xbb\xbf"))
            self.assertEqual(self.state.requests[-1]["query"], {"template": ["CAMPUS_HR"]})

            ali_path = Path(tmp_dir) / "alipay_batch.csv"
            ali_csv = self.client.export_payout_batch_csv("pb-1", template="ALIPAY_BATCH", output_path=ali_path)
            self.assertIn("out_biz_no,payee_account", ali_csv)
            self.assertTrue(ali_path.read_bytes().startswith(b"\xef\xbb\xbf"))
            self.assertEqual(self.state.requests[-1]["query"], {"template": ["ALIPAY_BATCH"]})


if __name__ == "__main__":
    unittest.main()
