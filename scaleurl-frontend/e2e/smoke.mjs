/**
 * End-to-end smoke test: drives the real UI against a running backend.
 *
 *   npm run e2e                       # app on http://localhost:5173, API on http://localhost:8080
 *   APP=http://localhost:4173 API=http://localhost:8080 BROWSER=msedge npm run e2e
 *
 * Uses an installed Chrome (or Edge with BROWSER=msedge) through playwright-core, so no
 * browser download is needed. Registers a fresh account each run; requires the default
 * rate limits or higher.
 */
import { chromium } from 'playwright-core'

const APP = (process.env.APP ?? 'http://localhost:5173').replace(/\/$/, '')
const API = (process.env.API ?? 'http://localhost:8080').replace(/\/$/, '')
const assert = (c, m) => { if (!c) throw new Error('ASSERT: ' + m); console.log('  ok -', m) }
const browser = await chromium.launch({ channel: process.env.BROWSER ?? 'chrome' })
const ctx = await browser.newContext({ viewport: { width: 1280, height: 860 } })
const page = await ctx.newPage()
const errors = []
page.on('pageerror', (e) => errors.push(String(e)))
const stamp = Date.now().toString(36)
const email = `flow-${stamp}@example.com`
const alias = `flow-${stamp}`

// register
await page.goto(`${APP}/register`)
await page.fill('#name', 'Flow Tester'); await page.fill('#email', email)
await page.fill('#password', 'FlowPass2026'); await page.fill('#confirm', 'FlowPass2026')
await page.click('button[type=submit]'); await page.waitForURL('**/app')
await page.waitForSelector('text=Create your first short link', { timeout: 10000 }); assert(true, 'new account sees the empty-state invitation')

// create with alias, checking live availability
await page.goto(`${APP}/app/links/new`)
await page.fill('#originalUrl', 'example.org/landing?utm_source=flow')
await page.fill('#customAlias', alias)
await page.waitForSelector('text=Available', { timeout: 5000 })
assert(true, 'alias availability check reports Available')
await page.click('button:has-text("Pick a date")')
await page.click('button:has-text("Create link")')
await page.waitForURL(/\/app\/links\/[0-9a-f-]{36}/)
await page.waitForSelector('text=Your link is live.'); assert(true, 'link detail shows the created banner')
const linkUrl = page.url()

// duplicate alias is rejected inline
await page.goto(`${APP}/app/links/new`)
await page.fill('#originalUrl', 'https://example.org/other'); await page.fill('#customAlias', alias.toUpperCase())
await page.waitForSelector('text=Taken', { timeout: 5000 }).catch(() => {})
const taken = await page.isVisible('text=/already taken|not available|Taken/i')
assert(taken, 'same alias in different case is reported as taken')

// visit the short link from a "visitor" context and watch the click arrive
const visitor = await fetch(`${API}/${alias}`, { redirect: 'manual', headers: { 'User-Agent': 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) Mobile/15E148 Safari/604.1', Referer: 'https://news.ycombinator.com/' } })
assert(visitor.status === 302 && visitor.headers.get('location') === 'https://example.org/landing?utm_source=flow', `redirect answers 302 to the destination (${visitor.status})`)
await page.goto(linkUrl)
await page.waitForFunction(() => document.body.innerText.includes('news.ycombinator.com'), null, { timeout: 30000 })
assert(true, 'the click appears in the link analytics with its referrer')

// edit the title
await page.click('button:has-text("Edit")')
await page.fill('#title', 'Flow landing page')
await page.click('button:has-text("Save changes")')
await page.waitForSelector('text=Changes saved')
await page.waitForSelector('dd:has-text("Flow landing page")'); assert(true, 'edited title is shown')

// disable -> visitors get 410
await page.click('button:has-text("Disable")')
await page.waitForSelector('text=/disabled/')
const gone = await fetch(`${API}/${alias}`, { redirect: 'manual', headers: { Accept: 'text/html' } })
const html = await gone.text()
assert(gone.status === 410 && /disabled/i.test(html), `disabled link answers 410 with an explanatory page (${gone.status})`)
await page.click('button:has-text("Enable")')
await page.waitForSelector('text=/enabled/')
const back = await fetch(`${API}/${alias}`, { redirect: 'manual' })
assert(back.status === 302, 're-enabled link redirects again')

// bulk delete from the table
await page.goto(`${APP}/app/links`)
await page.waitForSelector('table')
await page.click('th button[role=checkbox]')
await page.click('button:has-text("Delete selected")')
await page.click('[role=alertdialog] button:has-text("Delete")')
await page.waitForSelector('text=No links yet')
assert(true, 'bulk delete empties the table')
const deleted = await fetch(`${API}/${alias}`, { redirect: 'manual' })
assert(deleted.status === 404, `deleted link answers 404 (${deleted.status})`)

// session survives reload (refresh cookie), and sign-out ends it
await page.reload(); await page.waitForSelector('text=No links yet')
assert(true, 'reload restores the session from the refresh cookie')
await page.click('button[aria-label="Account menu"]'); await page.click('text=Sign out')
await page.waitForURL(`${APP}/`)
await page.goto(`${APP}/app`); await page.waitForURL('**/login')
assert(true, 'after sign-out, /app redirects to sign-in')

console.log('page errors:', errors.length ? errors : 'none')
await browser.close()
if (errors.length) process.exit(1)
