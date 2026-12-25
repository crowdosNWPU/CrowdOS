# CrowdOS TypeScript SDK (`@crowdos/sdk` v1.8.3)

Official **zero-dependency**, universal `fetch`-based TypeScript / ESM SDK for CrowdOS v1.8.3. Runs seamlessly in Node.js 18+, modern browsers, Cloudflare Workers, and Deno with full TypeScript types, scoped API keys (`X-CrowdOS-Api-Key`), multi-tenant workspace routing (`X-CrowdOS-Workspace`), Field-to-Dataset multi-format AI dataset exports (`STANDARD`, `YOLO`, `COCO`, `HUGGINGFACE`, `GEOPACKAGE`), 2D bounding-box annotations, worker appeals, bilateral RBAC & Recycle Bin governance, global audit logs, guest auto-sandbox isolation, encrypted worker payout profiles, electronic wallets, withdrawals, and pluggable payout gateway SPI execution.

## Installation

```bash
npm install ./sdk/typescript
```

## 10-Line Quickstart (TypeScript / ESM)

```ts
import { CrowdOSClient } from '@crowdos/sdk'

const client = new CrowdOSClient({ baseUrl: 'http://127.0.0.1:8080', apiKey: 'crdos_live_your_key', workspaceId: 'ws-default' })
const worker = await client.registerParticipant({ name: 'Alice', x: 48, y: 52, abilities: ['camera', 'noise'] })
const task = await client.createTask({ name: 'Library Noise Check', x: 50, y: 50, reward: 12, requiredAbilities: ['noise'] })
const dispatched = await client.dispatch('DefaultAlgo')
await client.submitData(task.id, { participantId: worker.id, value: 46.5, sensorReadings: { ambientNoiseDb: 46.5 } })
const latest = await client.getTask(task.id)
const zipBytes = await client.downloadDatasetZip({ format: 'STANDARD', onlyApproved: true })
const payoutCsv = await client.downloadPayoutCsv()
console.log({ status: latest.status, dispatched: dispatched.dispatchedTaskCount, zipBytes: zipBytes.byteLength, header: payoutCsv.split('\n')[0] })
```

## v1.8.0 Field-to-Dataset: YOLO / Hugging Face Export, 2D Annotations, Appeals & Payout Batches

```ts
import { CrowdOSClient } from '@crowdos/sdk'

const client = new CrowdOSClient({
  baseUrl: 'http://127.0.0.1:8080',
  apiKey: 'crdos_live_your_key',
  workspaceId: 'ws-campus'
})

// 1. Save normalized 2D bounding-box annotations ([0, 1]) on a photo submission
await client.saveAnnotations(
  't-200',
  'sub-1',
  [{ label: 'road_crack', x: 0.12, y: 0.24, width: 0.35, height: 0.28, confidence: 0.96 }],
  'qa-lead'
)

// 2. Download Ultralytics YOLO or Hugging Face ImageFolder dataset archives
const yoloZip = await client.downloadDatasetZip({
  format: 'YOLO',
  onlyApproved: true,
  workspaceId: 'ws-campus'
})
const hfZip = await client.downloadDatasetZip({
  format: 'HUGGINGFACE',
  onlyApproved: true
})
console.log({ yoloBytes: yoloZip.byteLength, hfBytes: hfZip.byteLength })

// 3. Handle worker appeal & resolution
await client.submitAppeal('t-200', 'sub-2', {
  participantId: 'p-1',
  reason: 'Photo captured inside geofence with valid EXIF'
})
await client.resolveAppeal('t-200', 'sub-2', {
  decision: 'UPHOLD',
  note: 'Verified on second review',
  reviewer: 'admin-ops',
  restoreCredibility: true
})

// 4. Freeze unpaid approved submissions into a payout batch, export CSV, and mark PAID
const batch = await client.createPayoutBatch({
  title: '2026-W52 Field Settlement',
  notes: 'Approved campus patrol submissions',
  workspaceId: 'ws-campus',
  createdBy: 'finance-lead'
})
const batchCsv = await client.downloadPayoutBatchCsv(batch.batchId)
const paid = await client.markPayoutBatchPaid(batch.batchId, {
  paidBy: 'finance-lead',
  notes: 'Payroll transfer cleared'
})
console.log({ batchId: paid.batchId, status: paid.status, csvHeader: batchCsv.split('\n')[0] })
```

## Exported Types & Methods

- **Classes**: `CrowdOSClient`, `CrowdOSApiError`
- **Types & Interfaces**: `CrowdOSClientOptions`, `UserRole`, `WorkerTier`, `DatasetExportFormat`, `AppealStatus`, `PayoutBatchStatus`, `PayoutMethod`, `WithdrawalStatus`, `PayoutCsvTemplate`, `AnnotationBox`, `SaveAnnotationsPayload`, `SubmitAppealPayload`, `ResolveAppealPayload`, `TaskSubmissionRecord`, `PayoutBatchItem`, `PayoutBatchRecord`, `CreatePayoutBatchPayload`, `MarkPayoutBatchPaidPayload`, `DeleteTaskResponse`, `PurgeTaskResponse`, `AuditLogRecord`, `AuditLogQueryParams`, `SandboxStatusResponse`, `SandboxSessionPayload`, `SandboxSessionResponse`, `WorkerPayoutProfileView`, `UpdatePayoutProfilePayload`, `WalletLedgerItem`, `WithdrawalRequestView`, `WorkerWalletView`, `CreateWithdrawalPayload`, `ListWithdrawalsParams`, `RejectWithdrawalPayload`, `PayoutGatewayView`, `ApprovePayoutBatchPayload`, `ExecutePayoutBatchPayload`, `ExecutePayoutBatchResponse`, `AttachPayoutReceiptPayload`, `DownloadDatasetOptions`, `DownloadPayoutOptions`, `CreateTaskPayload`, `WorkspaceRecord`, `MediaStorageStatus`, `SystemHealth`, `SystemSnapshot`, `LiveTask`, `LiveParticipant`, `DispatchPayload`, `DispatchResponse`, `RegisterParticipantPayload`, `SubmitDataPayload`, `SubmissionAck`, `DecomposePolygonPayload`, `DecomposeTaskResponse`
- **Methods**: `health`, `getSnapshot`, `getMediaStorageStatus`, `listWorkspaces`, `createWorkspace`, `createTask`, `listTasks`, `getTask`, `updateTask`, `deleteTask`, `batchTaskAction`, `listTaskTrash`, `restoreTask`, `purgeTask`, `dispatch`, `registerParticipant`, `deleteParticipant`, `submitData`, `decomposePolygon`, `saveAnnotations`, `submitAppeal`, `resolveAppeal`, `updateAuthSettings`, `listAuditLogs`, `exportAuditLogsCsv`, `getSandboxStatus`, `createSandboxSession`, `seedDemoScene`, `clearDemoData`, `getPayoutProfile`, `updatePayoutProfile`, `getWorkerWallet`, `createWithdrawal`, `listWithdrawals`, `rejectWithdrawal`, `listPayoutGateways`, `listPayoutBatches`, `createPayoutBatch`, `approvePayoutBatch`, `executePayoutBatch`, `attachPayoutReceipt`, `markPayoutBatchPaid`, `exportPayoutBatchCsv`, `downloadPayoutBatchCsv`, `downloadDatasetZip`, `downloadPayoutCsv`

## Error Handling

```ts
import { CrowdOSApiError } from '@crowdos/sdk'

try {
  await client.getTask('missing-id')
} catch (err) {
  if (err instanceof CrowdOSApiError) {
    console.error(err.statusCode, err.message, err.body)
  }
}
```

## Build & Smoke Test

```bash
cd sdk/typescript
npm run typecheck
node test/smoke.mjs
```
