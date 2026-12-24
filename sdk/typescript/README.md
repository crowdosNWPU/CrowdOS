# CrowdOS TypeScript SDK (`@crowdos/sdk` v1.6.0)

Official **zero-dependency**, universal `fetch`-based TypeScript / ESM SDK for CrowdOS v1.6.0. Runs seamlessly in Node.js 18+, modern browsers, Cloudflare Workers, and Deno with full TypeScript types, scoped API keys (`X-CrowdOS-Api-Key`), and multi-tenant workspace routing (`X-CrowdOS-Workspace`).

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
const zipBytes = await client.downloadDatasetZip({ onlyApproved: true })
const payoutCsv = await client.downloadPayoutCsv()
console.log({ status: latest.status, dispatched: dispatched.dispatchedTaskCount, zipBytes: zipBytes.byteLength, header: payoutCsv.split('\n')[0] })
```

## Exported Types & Methods

- **Classes**: `CrowdOSClient`, `CrowdOSApiError`
- **Interfaces**: `CrowdOSClientOptions`, `CreateTaskPayload`, `WorkspaceRecord`, `MediaStorageStatus`, `SystemHealth`, `SystemSnapshot`, `LiveTask`, `LiveParticipant`, `DispatchPayload`, `DispatchResponse`, `RegisterParticipantPayload`, `SubmitDataPayload`, `SubmissionAck`, `DecomposePolygonPayload`, `DecomposeTaskResponse`
- **Methods**: `health`, `getSnapshot`, `listWorkspaces`, `createWorkspace`, `createTask`, `listTasks`, `getTask`, `dispatch`, `registerParticipant`, `submitData`, `decomposePolygon`, `downloadDatasetZip`, `downloadPayoutCsv`, `getMediaStorageStatus`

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
