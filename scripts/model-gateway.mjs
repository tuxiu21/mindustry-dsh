// Run on the host. Keep upstream credentials and connection settings off the agent's filesystem.
import { createServer } from 'node:http'
import { chmodSync, chownSync, rmSync } from 'node:fs'
import { Readable } from 'node:stream'
import { pipeline } from 'node:stream/promises'

const { GAME_MODEL, UPSTREAM_URL, UPSTREAM_KEY, GATEWAY_AUTH } = process.env
if (!GAME_MODEL || (!GATEWAY_AUTH && (!UPSTREAM_URL || !UPSTREAM_KEY))) {
  throw Error('Set GAME_MODEL and either UPSTREAM_URL + UPSTREAM_KEY or an absolute GATEWAY_AUTH module path')
}
const credentials = GATEWAY_AUTH
  ? (await import(GATEWAY_AUTH)).default
  : async () => ({ url: UPSTREAM_URL, key: UPSTREAM_KEY })
const socket = '.run/chat.sock'
const reply = (res, status) => {
  if (!res.headersSent) res.writeHead(status, { 'content-type': 'application/json' })
  res.end(JSON.stringify({ error: { message: 'Gateway rejected or failed request', code: status } }))
}

const server = createServer(async (req, res) => {
  if (req.method !== 'POST' || req.url !== '/v1/chat/completions') return reply(res, 404)
  const controller = new AbortController()
  res.on('close', () => controller.abort())
  try {
    const chunks = []
    let size = 0
    for await (const part of req) {
      size += part.length
      if (size > 16 * 1024 * 1024) return reply(res, 413)
      chunks.push(part)
    }
    const data = Buffer.concat(chunks)
    let body
    try { body = JSON.parse(data) } catch { return reply(res, 400) }
    if (body?.model !== GAME_MODEL || !Array.isArray(body.messages)) return reply(res, 403)
    const { url, key } = await credentials()
    if (new URL(url).protocol !== 'https:' || !key) return reply(res, 500)
    const response = await fetch(url, {
      method: 'POST', redirect: 'error', signal: controller.signal,
      headers: { 'content-type': 'application/json', authorization: 'Bearer ' + key },
      body: data
    })
    console.log(new Date().toISOString(), 'chat', response.status, 'bytes', size,
      'tools', body.tools?.length ?? 0, 'stream', !!body.stream)
    if (!response.ok) {
      await response.body?.cancel()
      return reply(res, response.status)
    }
    res.writeHead(200, { 'content-type': response.headers.get('content-type') ?? 'application/json',
      'cache-control': 'no-store' })
    await pipeline(Readable.fromWeb(response.body), res)
  } catch {
    if (!res.destroyed && !res.headersSent) reply(res, 502)
    else res.destroy()
  }
})
server.maxConnections = 12
process.umask(0o077)
rmSync(socket, { force: true })
server.listen(socket, () => {
  if (process.getuid() === 0) chownSync(socket, 0, 1000)
  chmodSync(socket, 0o660)
  console.log('Model gateway ready')
})
