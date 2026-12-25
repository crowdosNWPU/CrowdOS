/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import http from 'node:http'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const sdkRoot = path.resolve(__dirname, '..')
const repoRoot = path.resolve(sdkRoot, '..', '..')

function findTscScript() {
  const candidates = [
    path.join(sdkRoot, 'node_modules', 'typescript', 'bin', 'tsc'),
    path.join(repoRoot, 'crowdos-web', 'node_modules', 'typescript', 'bin', 'tsc')
  ]
  for (const candidate of candidates) {
    if (fs.existsSync(candidate)) {
      return candidate
    }
  }
  return null
}

function compileToTempDir() {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'crowdos-ts-sdk-smoke-'))
  const tscScript = findTscScript()
  const args = [
    '-p',
    path.join(sdkRoot, 'tsconfig.json'),
    '--outDir',
    tmpDir
  ]
  if (tscScript) {
    execFileSync(process.execPath, [tscScript, ...args], { stdio: 'inherit' })
  } else {
    execFileSync(process.platform === 'win32' ? 'tsc.cmd' : 'tsc', args, { stdio: 'inherit' })
  }
  return tmpDir
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = []
    req.on('data', (chunk) => chunks.push(chunk))
    req.on('end', () => {
      if (chunks.length === 0) {
        resolve(null)
        return
      }
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')))
      } catch (err) {
        reject(err)
      }
    })
    req.on('error', reject)
  })
}

const SAMPLE_ZIP = Buffer.from([0x50, 0x4b, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00, 0x00, 0x00])
const SAMPLE_CSV = Buffer.from('\uFEFFparticipantId,displayName,totalReward\np-1,Alice,15.00\n', 'utf8')
const SAMPLE_PAYOUT_BATCH_CSV = Buffer.from(
  '\uFEFFbatch_id,status,participant_id,display_name,worker_tier,approved_submissions,task_ids,total_reward_cny,created_at,paid_at\npb-1,LOCKED,p-1,Alice,VERIFIED,2,t-200;t-201,35.00,1735000000000,\n',
  'utf8'
)
const SAMPLE_CAMPUS_HR_CSV = Buffer.from(
  '\uFEFFseq,recipient_name,school_or_unit,payout_method,account_number,amount_cny,task_summary,batch_id\n1,Alice,NWPU CS,BANK_CAMPUS,6222****8899,35.00,t-200;t-201,pb-1\n',
  'utf8'
)
const SAMPLE_ALIPAY_BATCH_CSV = Buffer.from(
  '\uFEFFout_biz_no,payee_account,payee_real_name,amount_cny,remark\nIDEM-pb-1-1,138****5678,Alice,35.00,CrowdOS Batch pb-1\n',
  'utf8'
)
const SAMPLE_AUDIT_LOGS_CSV = Buffer.from(
  '\uFEFFaudit_id,workspace_id,actor_user_id,actor_username,actor_role,action,target_type,target_id,summary,client_ip,created_at\naud-1,ws-field,u-admin,admin,ADMIN,TASK_RESTORE,TASK,t-200,Restored task t-200,127.0.0.1,1735000010000\n',
  'utf8'
)

async function run() {
  const tmpDir = compileToTempDir()
  let server
  try {
    const mod = await import(pathToFileURL(path.join(tmpDir, 'index.js')).href)
    const { CrowdOSClient, CrowdOSApiError, SDK_VERSION } = mod
    assert.equal(SDK_VERSION, '1.8.3')

    const recorded = []
    server = http.createServer(async (req, res) => {
      const url = new URL(req.url ?? '/', 'http://127.0.0.1')
      const body = await readJsonBody(req)
      recorded.push({
        method: req.method,
        pathname: url.pathname,
        searchParams: Object.fromEntries(url.searchParams.entries()),
        apiKey: req.headers['x-crowdos-api-key'] ?? null,
        workspace: req.headers['x-crowdos-workspace'] ?? null,
        body
      })

      const sendJson = (status, data) => {
        const buf = Buffer.from(JSON.stringify(data), 'utf8')
        res.writeHead(status, {
          'Content-Type': 'application/json; charset=utf-8',
          'Content-Length': buf.length
        })
        res.end(buf)
      }

      if (req.headers['x-crowdos-api-key'] === 'bad-key') {
        sendJson(401, { status: 401, error: 'Unauthorized', message: 'Invalid or disabled API key' })
        return
      }

      if (req.method === 'GET' && url.pathname === '/api/v1/system/health') {
        sendJson(200, { status: 'UP', version: '1.8.3', totalTasks: 1 })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/system/snapshot') {
        sendJson(200, { health: { status: 'UP', version: '1.8.3' }, tasks: [], participants: [] })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/system/media-storage') {
        sendJson(200, { storageType: 'S3', endpoint: 'http://minio:9000', bucket: 'crowdos-media', healthy: true })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/workspaces') {
        sendJson(200, [{ workspaceId: 'ws-default', name: 'Default', slug: 'default', defaultWorkspace: true, createdAt: 1, updatedAt: 1, taskCount: 1, campaignCount: 1 }])
      } else if (req.method === 'POST' && url.pathname === '/api/v1/workspaces') {
        sendJson(201, { workspaceId: 'ws-city', ...body, defaultWorkspace: false, createdAt: 2, updatedAt: 2, taskCount: 0, campaignCount: 0 })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks') {
        sendJson(201, { id: 't-200', status: 'READY', ...body })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/tasks') {
        sendJson(200, [{ id: 't-200', title: 'Gold Task', status: 'READY', workspaceId: req.headers['x-crowdos-workspace'] }])
      } else if (req.method === 'GET' && url.pathname === '/api/v1/tasks/t-200') {
        sendJson(200, { id: 't-200', title: 'Gold Task', status: 'IN_PROGRESS', x: 10, y: 20, taskType: 'NUMERIC' })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/dispatch') {
        sendJson(200, { algorithm: body?.algorithm ?? 'DefaultAlgo', dispatchedTaskCount: 1, totalAssignedWorkers: 1 })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/participants') {
        sendJson(201, { id: 'p-1', status: 'ONLINE', ...body })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/t-200/submissions') {
        sendJson(201, { taskSubmissionCount: 1, autoEvaluated: false, submission: body })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/decompose/polygon') {
        sendJson(201, { group: { groupId: 'grp-9', name: body?.title, totalTasks: 4 }, createdTasks: [{ id: 't-g1' }] })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/campaigns/current/export/dataset.zip') {
        res.writeHead(200, { 'Content-Type': 'application/zip', 'Content-Length': SAMPLE_ZIP.length })
        res.end(SAMPLE_ZIP)
      } else if (req.method === 'GET' && url.pathname === '/api/v1/campaigns/current/export/payout.csv') {
        res.writeHead(200, { 'Content-Type': 'text/csv;charset=UTF-8', 'Content-Length': SAMPLE_CSV.length })
        res.end(SAMPLE_CSV)
      } else if (req.method === 'PUT' && url.pathname === '/api/v1/tasks/t-200/submissions/sub-1/annotations') {
        sendJson(200, {
          submissionId: 'sub-1',
          taskId: 't-200',
          participantId: 'p-1',
          annotations: body?.annotations ?? [],
          reviewedBy: body?.reviewer ?? null
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/t-200/submissions/sub-1/appeal') {
        sendJson(200, {
          submissionId: 'sub-1',
          taskId: 't-200',
          participantId: body?.participantId ?? 'p-1',
          reviewStatus: 'REJECTED',
          appealStatus: 'PENDING',
          appealReason: body?.reason ?? '',
          appealedAt: 1735000001000
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/t-200/submissions/sub-1/appeal/resolve') {
        const upheld = body?.decision === 'UPHOLD'
        sendJson(200, {
          submissionId: 'sub-1',
          taskId: 't-200',
          participantId: 'p-1',
          reviewStatus: upheld ? 'APPROVED' : 'REJECTED',
          appealStatus: upheld ? 'UPHELD' : 'DENIED',
          appealResolutionNote: body?.note ?? '',
          appealResolvedBy: body?.reviewer ?? null,
          appealResolvedAt: 1735000002000
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/payout-batches') {
        sendJson(200, [
          {
            batchId: 'pb-1',
            workspaceId: req.headers['x-crowdos-workspace'] ?? 'ws-default',
            title: 'December Batch',
            status: 'LOCKED',
            createdAt: 1735000000000,
            workerCount: 1,
            submissionCount: 2,
            totalAmount: 35.0,
            items: [
              {
                participantId: 'p-1',
                displayName: 'Alice',
                workerTier: 'VERIFIED',
                approvedCount: 2,
                taskIds: ['t-200', 't-201'],
                submissionIds: ['sub-1', 'sub-2'],
                totalReward: 35.0
              }
            ]
          }
        ])
      } else if (req.method === 'POST' && url.pathname === '/api/v1/payout-batches') {
        sendJson(201, {
          batchId: 'pb-1',
          workspaceId: body?.workspaceId ?? 'ws-default',
          title: body?.title ?? 'Batch',
          notes: body?.notes ?? '',
          createdBy: body?.createdBy ?? null,
          status: 'LOCKED',
          createdAt: 1735000000000,
          workerCount: 1,
          submissionCount: 2,
          totalAmount: 35.0,
          items: []
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/payout-batches/pb-1/mark-paid') {
        sendJson(200, {
          batchId: 'pb-1',
          workspaceId: 'ws-field',
          title: 'December Batch',
          status: 'PAID',
          paidBy: body?.paidBy ?? null,
          notes: body?.notes ?? '',
          paidAt: 1735000005000,
          createdAt: 1735000000000,
          workerCount: 1,
          submissionCount: 2,
          totalAmount: 35.0,
          items: []
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/payout-batches/pb-1/export.csv') {
        const tpl = (url.searchParams.get('template') ?? 'STANDARD').toUpperCase()
        const buf =
          tpl === 'CAMPUS_HR'
            ? SAMPLE_CAMPUS_HR_CSV
            : tpl === 'ALIPAY_BATCH'
              ? SAMPLE_ALIPAY_BATCH_CSV
              : SAMPLE_PAYOUT_BATCH_CSV
        res.writeHead(200, {
          'Content-Type': 'text/csv;charset=UTF-8',
          'Content-Length': buf.length
        })
        res.end(buf)
      } else if (req.method === 'DELETE' && url.pathname === '/api/v1/participants/p-1') {
        sendJson(200, {
          deleted: true,
          participantId: 'p-1',
          purgedProfile: url.searchParams.get('purgeProfile') === 'true',
          releasedTaskIds: ['t-200'],
          removedEdgeCount: 1
        })
      } else if (req.method === 'PUT' && url.pathname === '/api/v1/tasks/t-200') {
        sendJson(200, { id: 't-200', status: 'READY', x: 10, y: 20, taskType: 'PHOTO', ...body })
      } else if (req.method === 'DELETE' && url.pathname === '/api/v1/tasks/t-200') {
        sendJson(200, {
          taskId: 't-200',
          deleted: true,
          softDeleted: true,
          deletedAt: 1735000003000,
          deletedBy: 'admin',
          deleteReason: url.searchParams.get('reason') ?? ''
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/tasks/trash') {
        sendJson(200, [
          {
            id: 't-200',
            title: 'Soft Deleted Task',
            x: 10,
            y: 20,
            taskType: 'PHOTO',
            status: 'READY',
            workspaceId: req.headers['x-crowdos-workspace'] ?? 'ws-default',
            deletedAt: 1735000003000,
            deletedBy: 'admin',
            deleteReason: 'accidental'
          }
        ])
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/t-200/restore') {
        sendJson(200, {
          id: 't-200',
          title: 'Soft Deleted Task',
          x: 10,
          y: 20,
          taskType: 'PHOTO',
          status: 'READY',
          deletedAt: null
        })
      } else if (req.method === 'DELETE' && url.pathname === '/api/v1/tasks/t-200/purge') {
        sendJson(200, { taskId: 't-200', purged: true })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/tasks/batch') {
        sendJson(200, {
          action: body?.action ?? 'CLOSE',
          requestedCount: (body?.taskIds ?? []).length,
          succeededCount: 1,
          failedTaskIds: ['t-missing'],
          message: 'Batch completed'
        })
      } else if (req.method === 'PUT' && url.pathname === '/api/v1/auth/settings') {
        sendJson(200, {
          enabled: Boolean(body?.enabled),
          authenticated: true,
          headerName: 'X-CrowdOS-Passcode',
          queryParamName: 'passcode',
          authMode: body?.enabled ? 'RBAC_JWT' : 'DISABLED',
          allowMemberSelfPublish: body?.allowMemberSelfPublish ?? true
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/audit-logs') {
        sendJson(200, [
          {
            auditId: 'aud-1',
            workspaceId: url.searchParams.get('workspaceId') ?? req.headers['x-crowdos-workspace'] ?? 'ws-default',
            actorUserId: 'u-admin',
            actorUsername: url.searchParams.get('actor') ?? 'admin',
            actorRole: 'ADMIN',
            action: url.searchParams.get('action') ?? 'TASK_RESTORE',
            targetType: 'TASK',
            targetId: 't-200',
            summary: 'Restored task t-200',
            clientIp: '127.0.0.1',
            createdAt: 1735000010000
          }
        ])
      } else if (req.method === 'GET' && url.pathname === '/api/v1/audit-logs/export.csv') {
        res.writeHead(200, {
          'Content-Type': 'text/csv;charset=UTF-8',
          'Content-Length': SAMPLE_AUDIT_LOGS_CSV.length
        })
        res.end(SAMPLE_AUDIT_LOGS_CSV)
      } else if (req.method === 'GET' && url.pathname === '/api/v1/demo/sandbox-status') {
        const ws = req.headers['x-crowdos-workspace'] ?? 'ws-default'
        sendJson(200, {
          autoSandbox: true,
          lockAuthSettings: true,
          sandboxTtlHours: 24,
          activeSandboxCount: 2,
          currentWorkspaceId: ws,
          isGuestWorkspace: ws.startsWith('ws-guest-'),
          expiresAt: 1735086400000
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/demo/sandbox-session') {
        sendJson(200, {
          workspaceId: body?.existingWorkspaceId ?? 'ws-guest-9f8e7d6c',
          name: 'Guest Sandbox',
          createdAt: 1735000000000,
          expiresAt: 1735086400000,
          ttlHours: 24,
          seeded: Boolean(body?.seedDemo ?? true),
          autoSandbox: true,
          lockAuthSettings: true,
          invitePath: '/?workspace=ws-guest-9f8e7d6c',
          message: 'Sandbox created'
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/demo/seed') {
        sendJson(200, {
          workerCount: 2,
          taskCount: 2,
          submissionCount: 1,
          message: 'Seeded demo scene',
          snapshot: { health: { status: 'UP', version: '1.8.3' }, tasks: [], participants: [] }
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/demo/clear') {
        sendJson(200, {
          removedParticipants: body?.clearVirtualOnly ? 2 : 4,
          removedTasks: body?.clearVirtualOnly ? 0 : 2,
          message: 'Cleared demo data',
          snapshot: { health: { status: 'UP', version: '1.8.3' }, tasks: [], participants: [] }
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/participants/p-1/payout-profile') {
        sendJson(200, {
          participantId: 'p-1',
          workspaceId: req.headers['x-crowdos-workspace'] ?? 'ws-default',
          payoutMethod: 'ALIPAY',
          accountName: 'Alice',
          accountMasked: '138****5678',
          hasAccountNumber: true,
          bankOrSchoolUnit: 'NWPU CS',
          qrMediaId: 'm-qr-1',
          qrMediaUrl: '/api/v1/media/m-qr-1',
          configured: true,
          updatedAt: 1735000004000
        })
      } else if (req.method === 'PUT' && url.pathname === '/api/v1/participants/p-1/payout-profile') {
        sendJson(200, {
          participantId: 'p-1',
          workspaceId: body?.workspaceId ?? req.headers['x-crowdos-workspace'] ?? 'ws-default',
          payoutMethod: body?.payoutMethod ?? 'ALIPAY',
          accountName: body?.accountName ?? null,
          accountMasked: '138****5678',
          hasAccountNumber: Boolean(body?.accountNumber),
          bankOrSchoolUnit: body?.bankOrSchoolUnit ?? null,
          qrMediaId: body?.qrMediaId ?? null,
          qrMediaUrl: body?.qrMediaId ? `/api/v1/media/${body.qrMediaId}` : null,
          configured: true,
          updatedAt: 1735000004500
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/participants/p-1/wallet') {
        sendJson(200, {
          participantId: 'p-1',
          workspaceId: req.headers['x-crowdos-workspace'] ?? 'ws-default',
          displayName: 'Alice',
          frozenPendingReviewCny: 10,
          availableBalanceCny: 35,
          batchedPendingPayoutCny: 0,
          pendingWithdrawalCny: 0,
          paidTotalCny: 50,
          totalEarnedCny: 95,
          ledger: [{ entryId: 'led-1', status: 'PAID', amountCny: 50, timestamp: 1735000005000 }],
          withdrawals: [],
          generatedAt: 1735000005000
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/withdrawals') {
        sendJson(201, {
          requestId: 'wd-1',
          workspaceId: body?.workspaceId ?? req.headers['x-crowdos-workspace'] ?? 'ws-default',
          participantId: body?.participantId ?? 'p-1',
          amountCny: body?.amountCny ?? 35,
          status: 'PENDING',
          note: body?.note ?? '',
          createdAt: 1735000006000
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/withdrawals') {
        sendJson(200, [
          {
            requestId: 'wd-1',
            workspaceId: url.searchParams.get('workspaceId') ?? req.headers['x-crowdos-workspace'] ?? 'ws-default',
            participantId: url.searchParams.get('participantId') ?? 'p-1',
            amountCny: 35,
            status: url.searchParams.get('status') ?? 'PENDING',
            createdAt: 1735000006000
          }
        ])
      } else if (req.method === 'POST' && url.pathname === '/api/v1/withdrawals/wd-1/reject') {
        sendJson(200, {
          requestId: 'wd-1',
          workspaceId: 'ws-field',
          participantId: 'p-1',
          amountCny: 35,
          status: 'REJECTED',
          note: body?.reason ?? body?.note ?? '',
          processedBy: body?.processedBy ?? null,
          createdAt: 1735000006000,
          processedAt: 1735000007000
        })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/payout-gateways') {
        sendJson(200, [
          {
            gatewayId: 'MANUAL_OFFLINE',
            displayName: 'Manual Offline / QR',
            liveMoney: false,
            configured: true,
            capabilities: { singleLimitCny: 200, dailyLimitCny: 2000, requiresRbac: false, requiresDualApproval: false, supportsAsyncQuery: false }
          },
          {
            gatewayId: 'MOCK_SANDBOX',
            displayName: 'CrowdOS Mock Sandbox Gateway',
            liveMoney: false,
            configured: true,
            capabilities: { singleLimitCny: 200, dailyLimitCny: 2000, requiresRbac: false, requiresDualApproval: true, supportsAsyncQuery: true }
          }
        ])
      } else if (req.method === 'POST' && url.pathname === '/api/v1/payout-batches/pb-1/approve') {
        sendJson(200, {
          batchId: 'pb-1',
          workspaceId: 'ws-field',
          title: 'December Batch',
          status: 'APPROVED_FOR_PAYOUT',
          approvedBy: body?.approvedBy ?? null,
          approvedAt: 1735000008000,
          createdAt: 1735000000000,
          workerCount: 1,
          submissionCount: 2,
          totalAmount: 35,
          items: []
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/payout-batches/pb-1/execute') {
        sendJson(200, {
          batchId: 'pb-1',
          workspaceId: 'ws-field',
          title: 'December Batch',
          status: 'PAID',
          gatewayId: body?.gatewayId ?? 'MOCK_SANDBOX',
          idempotencyKey: body?.idempotencyKey ?? 'IDEM-pb-1',
          gatewayTxId: 'SBX-TX-ABCDEF12345678',
          idempotentReplay: false,
          statusTransitions: ['APPROVED_FOR_PAYOUT', 'PROCESSING', 'PAID'],
          createdAt: 1735000000000,
          workerCount: 1,
          submissionCount: 2,
          totalAmount: 35,
          items: []
        })
      } else if (req.method === 'POST' && url.pathname === '/api/v1/payout-batches/pb-1/receipt') {
        sendJson(200, {
          batchId: 'pb-1',
          workspaceId: 'ws-field',
          title: 'December Batch',
          status: 'PAID',
          receiptMediaId: body?.receiptMediaId ?? null,
          receiptMediaUrl: body?.receiptMediaId ? `/api/v1/media/${body.receiptMediaId}` : null,
          createdAt: 1735000000000,
          workerCount: 1,
          submissionCount: 2,
          totalAmount: 35,
          items: []
        })
      } else {
        sendJson(404, { status: 404, error: 'Not Found', message: `Not found: ${url.pathname}` })
      }
    })

    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve))
    const addr = server.address()
    const baseUrl = `http://127.0.0.1:${addr.port}`

    const client = new CrowdOSClient({
      baseUrl,
      apiKey: 'crdos_live_ts_key',
      workspaceId: 'ws-field'
    })

    // 1. Health, snapshot & storage status + auth/workspace headers
    const health = await client.health()
    assert.equal(health.version, '1.8.3')
    assert.equal(recorded.at(-1).apiKey, 'crdos_live_ts_key')
    assert.equal(recorded.at(-1).workspace, 'ws-field')

    const snapshot = await client.getSnapshot()
    assert.equal(snapshot.health.status, 'UP')

    const storage = await client.getMediaStorageStatus()
    assert.equal(storage.storageType, 'S3')
    assert.equal(storage.healthy, true)

    // 2. Workspaces
    const workspaces = await client.listWorkspaces()
    assert.equal(workspaces[0].workspaceId, 'ws-default')
    const createdWs = await client.createWorkspace({ name: 'City', slug: 'city', description: 'Urban grid' })
    assert.equal(createdWs.workspaceId, 'ws-city')

    // 3. createTask + listTasks + getTask + dispatch
    const task = await client.createTask({
      name: 'Gold Calibration',
      x: 12,
      y: 34,
      latitude: 34.0321,
      longitude: 108.7654,
      reward: 20,
      minWorkerTier: 'VERIFIED',
      goldStandard: true,
      goldExpectedNumeric: 42.0,
      requiredAbilities: ['noise', 'camera'],
      formTemplateId: 'tpl-noise'
    })
    assert.equal(task.id, 't-200')
    assert.equal(recorded.at(-1).body.title, 'Gold Calibration')
    assert.equal(recorded.at(-1).body.rewardPool, 20)
    assert.deepEqual(recorded.at(-1).body.requiredSkills, ['noise', 'camera'])
    assert.equal(recorded.at(-1).body.minWorkerTier, 'VERIFIED')
    assert.equal(recorded.at(-1).body.goldStandard, true)
    assert.equal(recorded.at(-1).body.workspaceId, 'ws-field')

    const listed = await client.listTasks('ws-override')
    assert.equal(listed[0].workspaceId, 'ws-override')
    assert.equal(recorded.at(-1).searchParams.workspaceId, 'ws-override')
    assert.equal(recorded.at(-1).workspace, 'ws-override')

    const fetched = await client.getTask('t-200')
    assert.equal(fetched.status, 'IN_PROGRESS')

    const dispatched = await client.dispatch('PTAP')
    assert.equal(dispatched.algorithm, 'PTAP')
    assert.equal(dispatched.dispatchedTaskCount, 1)

    // 4. Participant, submission & polygon decomposition
    const worker = await client.registerParticipant({ name: 'Alice', x: 10, y: 20, abilities: ['noise'] })
    assert.equal(worker.id, 'p-1')
    assert.deepEqual(recorded.at(-1).body.skills, ['noise'])

    const ack = await client.submitData('t-200', { participantId: 'p-1', value: 42.1 })
    assert.equal(ack.submission.numericValue, 42.1)

    const poly = await client.decomposePolygon({
      name: 'Quad Grid',
      polygon: [
        { lat: 34.03, lng: 108.76 },
        [34.03, 108.77],
        [34.035, 108.77]
      ],
      gridRows: 2,
      gridCols: 2
    })
    assert.equal(poly.group.groupId, 'grp-9')
    assert.equal(recorded.at(-1).body.vertices.length, 3)

    // 5. Binary dataset ZIP (0-arg backwards compat + v1.8.2 YOLO/workspace params) & payout CSV
    const defaultZip = await client.downloadDatasetZip()
    assert.ok(defaultZip instanceof Uint8Array)
    assert.deepEqual(Buffer.from(defaultZip), SAMPLE_ZIP)
    assert.equal(recorded.at(-1).searchParams.format, 'STANDARD')
    assert.equal(recorded.at(-1).searchParams.onlyApproved, 'false')
    assert.equal(recorded.at(-1).workspace, 'ws-field')

    const yoloZip = await client.downloadDatasetZip({
      format: 'YOLO',
      onlyApproved: true,
      workspaceId: 'ws-vision'
    })
    assert.ok(yoloZip instanceof Uint8Array)
    assert.deepEqual(Buffer.from(yoloZip), SAMPLE_ZIP)
    assert.equal(recorded.at(-1).searchParams.format, 'YOLO')
    assert.equal(recorded.at(-1).searchParams.onlyApproved, 'true')
    assert.equal(recorded.at(-1).searchParams.workspaceId, 'ws-vision')
    assert.equal(recorded.at(-1).workspace, 'ws-vision')

    const csv = await client.downloadPayoutCsv()
    assert.ok(csv.startsWith('participantId,displayName,totalReward'))
    assert.ok(csv.includes('p-1,Alice,15.00'))

    // 6. v1.8.2 2D annotations, worker appeals & payout batches
    const annotated = await client.saveAnnotations(
      't-200',
      'sub-1',
      [{ id: 'box-1', label: 'road_crack', x: 0.1, y: 0.2, width: 0.3, height: 0.4, confidence: 0.95 }],
      'reviewer-alice'
    )
    assert.equal(annotated.annotations.length, 1)
    assert.equal(recorded.at(-1).method, 'PUT')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200/submissions/sub-1/annotations')
    assert.equal(recorded.at(-1).body.reviewer, 'reviewer-alice')
    assert.equal(recorded.at(-1).body.annotations[0].label, 'road_crack')

    const appealed = await client.submitAppeal('t-200', 'sub-1', {
      participantId: 'p-1',
      reason: 'EXIF GPS matches north gate'
    })
    assert.equal(appealed.appealStatus, 'PENDING')
    assert.equal(recorded.at(-1).method, 'POST')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200/submissions/sub-1/appeal')
    assert.deepEqual(recorded.at(-1).body, {
      participantId: 'p-1',
      reason: 'EXIF GPS matches north gate'
    })

    const resolved = await client.resolveAppeal('t-200', 'sub-1', {
      decision: 'UPHOLD',
      note: 'Manual EXIF check passed',
      reviewer: 'admin-bob',
      restoreCredibility: true
    })
    assert.equal(resolved.appealStatus, 'UPHELD')
    assert.equal(resolved.reviewStatus, 'APPROVED')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200/submissions/sub-1/appeal/resolve')
    assert.deepEqual(recorded.at(-1).body, {
      decision: 'UPHOLD',
      note: 'Manual EXIF check passed',
      reviewer: 'admin-bob',
      restoreCredibility: true
    })

    const createdBatch = await client.createPayoutBatch({
      title: 'December Settlement',
      notes: 'Approved field patrol tasks',
      workspaceId: 'ws-finance',
      createdBy: 'admin-bob'
    })
    assert.equal(createdBatch.batchId, 'pb-1')
    assert.equal(createdBatch.status, 'LOCKED')
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-batches')
    assert.equal(recorded.at(-1).workspace, 'ws-finance')
    assert.deepEqual(recorded.at(-1).body, {
      title: 'December Settlement',
      notes: 'Approved field patrol tasks',
      workspaceId: 'ws-finance',
      createdBy: 'admin-bob'
    })

    const batches = await client.listPayoutBatches('ws-finance')
    assert.equal(batches.length, 1)
    assert.equal(batches[0].batchId, 'pb-1')
    assert.equal(recorded.at(-1).searchParams.workspaceId, 'ws-finance')
    assert.equal(recorded.at(-1).workspace, 'ws-finance')

    const batchCsv = await client.downloadPayoutBatchCsv('pb-1')
    assert.ok(batchCsv.startsWith('batch_id,status,participant_id'))
    assert.ok(batchCsv.includes('pb-1,LOCKED,p-1,Alice,VERIFIED'))
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-batches/pb-1/export.csv')

    const paidBatch = await client.markPayoutBatchPaid('pb-1', {
      paidBy: 'finance-ops',
      notes: 'Payroll transfer completed'
    })
    assert.equal(paidBatch.status, 'PAID')
    assert.equal(paidBatch.paidBy, 'finance-ops')
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-batches/pb-1/mark-paid')
    assert.deepEqual(recorded.at(-1).body, {
      paidBy: 'finance-ops',
      notes: 'Payroll transfer completed'
    })

    // 7. v1.8.2 Participant Eviction, Online Task Edit, Batch Actions, Runtime RBAC & Demo Lifecycle
    const evicted = await client.deleteParticipant('p-1', true)
    assert.equal(evicted.deleted, true)
    assert.equal(evicted.participantId, 'p-1')
    assert.equal(evicted.purgedProfile, true)
    assert.deepEqual(evicted.releasedTaskIds, ['t-200'])
    assert.equal(recorded.at(-1).method, 'DELETE')
    assert.equal(recorded.at(-1).pathname, '/api/v1/participants/p-1')
    assert.equal(recorded.at(-1).searchParams.purgeProfile, 'true')

    const edited = await client.updateTask('t-200', {
      title: 'Updated Task Title',
      reward: 55,
      slaMinutes: 45,
      openForClaim: false,
      requireSecondReview: true,
      requiredAbilities: ['photo', 'gps']
    })
    assert.equal(edited.title, 'Updated Task Title')
    assert.equal(recorded.at(-1).method, 'PUT')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200')
    assert.equal(recorded.at(-1).body.rewardPool, 55)
    assert.deepEqual(recorded.at(-1).body.requiredSkills, ['photo', 'gps'])

    const batchRes = await client.batchTaskAction({
      action: 'CLOSE',
      taskIds: ['t-200', 't-missing'],
      closeReason: 'Shift ended'
    })
    assert.equal(batchRes.action, 'CLOSE')
    assert.equal(batchRes.succeededCount, 1)
    assert.deepEqual(batchRes.failedTaskIds, ['t-missing'])
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/batch')

    const authSettings = await client.updateAuthSettings({
      enabled: true,
      workerInviteCode: 'NWPU2026',
      allowMemberSelfPublish: true
    })
    assert.equal(authSettings.enabled, true)
    assert.equal(authSettings.allowMemberSelfPublish, true)
    assert.equal(recorded.at(-1).method, 'PUT')
    assert.equal(recorded.at(-1).pathname, '/api/v1/auth/settings')
    assert.deepEqual(recorded.at(-1).body, {
      enabled: true,
      workerInviteCode: 'NWPU2026',
      allowMemberSelfPublish: true
    })

    const seeded = await client.seedDemoScene()
    assert.equal(seeded.workerCount, 2)
    assert.equal(seeded.taskCount, 2)
    assert.equal(seeded.submissionCount, 1)
    assert.equal(recorded.at(-1).pathname, '/api/v1/demo/seed')

    const clearedVirtual = await client.clearDemoData({ clearVirtualOnly: true })
    assert.equal(clearedVirtual.removedParticipants, 2)
    assert.equal(clearedVirtual.removedTasks, 0)
    assert.equal(recorded.at(-1).pathname, '/api/v1/demo/clear')
    assert.deepEqual(recorded.at(-1).body, { clearVirtualOnly: true })

    const clearedAll = await client.clearDemoData()
    assert.equal(clearedAll.removedParticipants, 4)
    assert.equal(clearedAll.removedTasks, 2)

    // 8. v1.8.3 Milestone 15: Soft-Delete Recycle Bin, Audit Logs & Auto-Sandbox
    const softDel = await client.deleteTask('t-200', { force: true, reason: 'cleanup' })
    assert.equal(softDel.deleted, true)
    assert.equal(softDel.softDeleted, true)
    assert.equal(recorded.at(-1).method, 'DELETE')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200')
    assert.equal(recorded.at(-1).searchParams.force, 'true')
    assert.equal(recorded.at(-1).searchParams.reason, 'cleanup')

    const trash = await client.listTaskTrash('ws-gov')
    assert.equal(trash.length, 1)
    assert.equal(trash[0].id, 't-200')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/trash')
    assert.equal(recorded.at(-1).searchParams.workspaceId, 'ws-gov')
    assert.equal(recorded.at(-1).workspace, 'ws-gov')

    const restored = await client.restoreTask('t-200')
    assert.equal(restored.id, 't-200')
    assert.equal(restored.deletedAt, null)
    assert.equal(recorded.at(-1).method, 'POST')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200/restore')

    const purged = await client.purgeTask('t-200')
    assert.equal(purged.purged, true)
    assert.equal(recorded.at(-1).method, 'DELETE')
    assert.equal(recorded.at(-1).pathname, '/api/v1/tasks/t-200/purge')

    const auditLogs = await client.listAuditLogs({
      action: 'TASK_RESTORE',
      actor: 'admin',
      limit: 50,
      workspaceId: 'ws-gov'
    })
    assert.equal(auditLogs.length, 1)
    assert.equal(auditLogs[0].auditId, 'aud-1')
    assert.equal(recorded.at(-1).pathname, '/api/v1/audit-logs')
    assert.equal(recorded.at(-1).searchParams.action, 'TASK_RESTORE')
    assert.equal(recorded.at(-1).searchParams.actor, 'admin')
    assert.equal(recorded.at(-1).searchParams.limit, '50')

    const auditCsv = await client.exportAuditLogsCsv({ action: 'TASK_RESTORE', limit: 200 })
    assert.ok(auditCsv.startsWith('audit_id,workspace_id,actor_user_id'))
    assert.ok(auditCsv.includes('TASK_RESTORE'))
    assert.equal(recorded.at(-1).pathname, '/api/v1/audit-logs/export.csv')

    const sbxStatus = await client.getSandboxStatus('ws-guest-9f8e7d6c')
    assert.equal(sbxStatus.autoSandbox, true)
    assert.equal(sbxStatus.isGuestWorkspace, true)
    assert.equal(recorded.at(-1).pathname, '/api/v1/demo/sandbox-status')
    assert.equal(recorded.at(-1).searchParams.workspaceId, 'ws-guest-9f8e7d6c')

    const sbxSession = await client.createSandboxSession({
      seedDemo: true,
      resetExisting: false,
      existingWorkspaceId: 'ws-guest-9f8e7d6c'
    })
    assert.equal(sbxSession.workspaceId, 'ws-guest-9f8e7d6c')
    assert.equal(sbxSession.seeded, true)
    assert.equal(recorded.at(-1).method, 'POST')
    assert.equal(recorded.at(-1).pathname, '/api/v1/demo/sandbox-session')
    assert.deepEqual(recorded.at(-1).body, {
      seedDemo: true,
      resetExisting: false,
      existingWorkspaceId: 'ws-guest-9f8e7d6c'
    })

    // 9. v1.8.3 Milestone 16: Payout Profile, Worker Wallet, Withdrawals, SPI Gateways & Templates
    const updatedProfile = await client.updatePayoutProfile('p-1', {
      payoutMethod: 'ALIPAY',
      accountName: 'Alice',
      accountNumber: '13800135678',
      bankOrSchoolUnit: 'NWPU CS',
      qrMediaId: 'm-qr-1'
    })
    assert.equal(updatedProfile.accountMasked, '138****5678')
    assert.equal(updatedProfile.configured, true)
    assert.equal(recorded.at(-1).method, 'PUT')
    assert.equal(recorded.at(-1).pathname, '/api/v1/participants/p-1/payout-profile')
    assert.deepEqual(recorded.at(-1).body, {
      payoutMethod: 'ALIPAY',
      accountName: 'Alice',
      accountNumber: '13800135678',
      bankOrSchoolUnit: 'NWPU CS',
      qrMediaId: 'm-qr-1'
    })

    const fetchedProfile = await client.getPayoutProfile('p-1')
    assert.equal(fetchedProfile.qrMediaUrl, '/api/v1/media/m-qr-1')
    assert.equal(recorded.at(-1).pathname, '/api/v1/participants/p-1/payout-profile')

    const wallet = await client.getWorkerWallet('p-1')
    assert.equal(wallet.availableBalanceCny, 35)
    assert.equal(wallet.paidTotalCny, 50)
    assert.equal(recorded.at(-1).pathname, '/api/v1/participants/p-1/wallet')

    const createdWd = await client.createWithdrawal({
      participantId: 'p-1',
      amountCny: 35,
      note: 'Weekly payout'
    })
    assert.equal(createdWd.requestId, 'wd-1')
    assert.equal(createdWd.status, 'PENDING')
    assert.equal(recorded.at(-1).method, 'POST')
    assert.equal(recorded.at(-1).pathname, '/api/v1/withdrawals')
    assert.deepEqual(recorded.at(-1).body, {
      participantId: 'p-1',
      amountCny: 35,
      note: 'Weekly payout'
    })

    const wds = await client.listWithdrawals({
      status: 'PENDING',
      participantId: 'p-1',
      workspaceId: 'ws-fin'
    })
    assert.equal(wds.length, 1)
    assert.equal(recorded.at(-1).pathname, '/api/v1/withdrawals')
    assert.equal(recorded.at(-1).searchParams.status, 'PENDING')
    assert.equal(recorded.at(-1).searchParams.participantId, 'p-1')
    assert.equal(recorded.at(-1).searchParams.workspaceId, 'ws-fin')

    const rejectedWd = await client.rejectWithdrawal('wd-1', {
      reason: 'Blurry QR',
      note: 'Please re-upload',
      processedBy: 'admin-bob'
    })
    assert.equal(rejectedWd.status, 'REJECTED')
    assert.equal(rejectedWd.processedBy, 'admin-bob')
    assert.equal(recorded.at(-1).pathname, '/api/v1/withdrawals/wd-1/reject')

    const gateways = await client.listPayoutGateways()
    assert.equal(gateways.length, 2)
    assert.equal(gateways[1].gatewayId, 'MOCK_SANDBOX')
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-gateways')

    const approvedBatch = await client.approvePayoutBatch('pb-1', {
      approvedBy: 'admin-second',
      singleAdminConfirmToken: 'CONFIRM_SINGLE_ADMIN:pb-1',
      note: 'Verified disbursement'
    })
    assert.equal(approvedBatch.status, 'APPROVED_FOR_PAYOUT')
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-batches/pb-1/approve')
    assert.deepEqual(recorded.at(-1).body, {
      approvedBy: 'admin-second',
      singleAdminConfirmToken: 'CONFIRM_SINGLE_ADMIN:pb-1',
      note: 'Verified disbursement'
    })

    const execBatch = await client.executePayoutBatch('pb-1', {
      gatewayId: 'MOCK_SANDBOX',
      idempotencyKey: 'IDEM-pb-1',
      executedBy: 'admin-second',
      notes: 'Sandbox execution'
    })
    assert.equal(execBatch.status, 'PAID')
    assert.equal(execBatch.gatewayTxId, 'SBX-TX-ABCDEF12345678')
    assert.equal(execBatch.idempotentReplay, false)
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-batches/pb-1/execute')

    const receiptBatch = await client.attachPayoutReceipt('pb-1', {
      receiptMediaId: 'm-receipt-99',
      notes: 'Bank slip',
      uploadedBy: 'admin-bob'
    })
    assert.equal(receiptBatch.receiptMediaId, 'm-receipt-99')
    assert.equal(receiptBatch.receiptMediaUrl, '/api/v1/media/m-receipt-99')
    assert.equal(recorded.at(-1).pathname, '/api/v1/payout-batches/pb-1/receipt')

    const hrCsv = await client.exportPayoutBatchCsv('pb-1', 'CAMPUS_HR')
    assert.ok(hrCsv.includes('school_or_unit'))
    assert.equal(recorded.at(-1).searchParams.template, 'CAMPUS_HR')

    const alipayCsv = await client.exportPayoutBatchCsv('pb-1', 'ALIPAY_BATCH')
    assert.ok(alipayCsv.includes('out_biz_no,payee_account'))
    assert.equal(recorded.at(-1).searchParams.template, 'ALIPAY_BATCH')

    // 10. CrowdOSApiError on 404 & 401
    await assert.rejects(
      () => client.getTask('does-not-exist'),
      (err) => {
        assert.ok(err instanceof CrowdOSApiError)
        assert.equal(err.statusCode, 404)
        assert.match(err.message, /Not found/i)
        return true
      }
    )

    const badClient = new CrowdOSClient({ baseUrl, apiKey: 'bad-key' })
    await assert.rejects(
      () => badClient.health(),
      (err) => {
        assert.ok(err instanceof CrowdOSApiError)
        assert.equal(err.statusCode, 401)
        assert.match(err.message, /Invalid or disabled API key/i)
        return true
      }
    )

    console.log('PASS: @crowdos/sdk v1.8.3 TypeScript smoke tests (all 46 endpoints including M15 governance/trash/audit/sandbox & M16 wallet/withdrawals/SPI/templates verified)')
  } finally {
    if (server) {
      await new Promise((resolve) => server.close(resolve))
    }
    fs.rmSync(tmpDir, { recursive: true, force: true })
  }
}

run().catch((err) => {
  console.error(err)
  process.exit(1)
})
