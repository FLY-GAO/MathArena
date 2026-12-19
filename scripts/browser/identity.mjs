import { chromium } from 'playwright-core'
import { randomBytes } from 'node:crypto'
import { strict as assert } from 'node:assert'
import { mkdir } from 'node:fs/promises'

const browser = await chromium.launch({ channel: process.env.MA_BROWSER || 'msedge', headless:true })
const folder = 'test-results'
await mkdir(folder, {recursive:true})
try {
  const page = await browser.newPage({viewport:{width:1182,height:665}})
  const errors = []
  page.on('pageerror', e => errors.push(e.name))
  const button = name => page.getByRole('button',{name,exact:true})
  const text = name => page.getByText(name,{exact:true})
  const input = name => page.getByLabel(name,{exact:true})
  const shot = async name => {
    const size = await page.evaluate(() => [innerWidth, document.documentElement.scrollWidth])
    assert.ok(size[1] <= size[0], 'horizontal overflow '+name)
    await page.screenshot({path:folder+'/'+name+'.png',fullPage:true})
  }
  const random = () => randomBytes(10).toString('hex')
  const login = 'ui_'+random()
  const password = random()
  await page.goto('http://127.0.0.1:18089/login')
  await text('欢迎回来').waitFor()
  await shot('login')
  await text('立即注册').click()
  await input('账号').fill(login)
  await input('昵称').fill('研数同学')
  await input('密码').fill(password)
  await button('注册').click()
  await text('注册成功，请登录').waitFor()
  assert.equal(await input('账号').inputValue(),login)
  await input('密码').fill(password)
  await button('登录').click()
  await page.getByRole('heading',{name:'个人中心'}).waitFor()
  await shot('profile')
  await input('昵称').fill('日积月累')
  await button('数学三').click()
  await input('目标分数').fill('141')
  await button('保存修改').click()
  await text('修改已保存').waitFor()
  await page.reload()
  await page.getByRole('heading',{name:'个人中心'}).waitFor()
  assert.equal(await input('昵称').inputValue(),'日积月累')
  assert.equal(await input('目标分数').inputValue(),'141')
  assert.equal(await button('数学三').getAttribute('aria-pressed'),'true')
  for (const width of [1440,768,390,360]) {
    await page.setViewportSize({width,height:850})
    await shot('profile-'+width)
  }
  // 测试环境 access 生命周期为 10 秒，过期后的打卡会在轮换后自动重试。
  await new Promise(resolve => setTimeout(resolve,11000))
  const refreshed = page.waitForResponse(r => r.url().endsWith('/auth/refresh') && r.status()===200)
  await button('今日打卡').click()
  await refreshed
  await text('今日已打卡').waitFor()
  await button('退出登录').click()
  await text('欢迎回来').waitFor()
  await page.reload()
  await text('欢迎回来').waitFor()
  assert.equal(await text('注册成功，请登录').count(),0)
  await shot('login-mobile')
  assert.deepEqual(errors,[])
  console.log('PASS UI registration, login, profile, reload, silent refresh, checkin, logout and responsive widths')
} finally {
  await browser.close()
}
