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

async function run() {
  const tmpDir = compileToTempDir()
  let server
  try {
    const mod = await import(pathToFileURL(path.join(tmpDir, 'index.js')).href)
    const { CrowdOSClient, CrowdOSApiError } = mod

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
        sendJson(200, { status: 'UP', version: '1.6.0', totalTasks: 1 })
      } else if (req.method === 'GET' && url.pathname === '/api/v1/system/snapshot') {
        sendJson(200, { health: { status: 'UP', version: '1.6.0' }, tasks: [], participants: [] })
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
    assert.equal(health.version, '1.6.0')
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

    // 5. Binary dataset ZIP & payout CSV
    const zipBytes = await client.downloadDatasetZip({ onlyApproved: true })
    assert.ok(zipBytes instanceof Uint8Array)
    assert.deepEqual(Buffer.from(zipBytes), SAMPLE_ZIP)
    assert.equal(recorded.at(-1).searchParams.onlyApproved, 'true')

    const csv = await client.downloadPayoutCsv()
    assert.ok(csv.startsWith('participantId,displayName,totalReward'))
    assert.ok(csv.includes('p-1,Alice,15.00'))

    // 6. CrowdOSApiError on 404 & 401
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

    console.log('PASS: @crowdos/sdk TypeScript smoke tests (all 14 endpoints, headers, binary ZIP, CSV & error handling verified)')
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
