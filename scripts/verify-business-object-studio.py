"""只在隔离集成测试使用短期会话。creation 模式仅允许发布隔离仓库同步及并行规则。"""
from functools import partial
from http.server import SimpleHTTPRequestHandler,ThreadingHTTPServer
from threading import Thread
from pathlib import Path
from urllib.request import Request,urlopen
from urllib.error import HTTPError
from playwright.sync_api import sync_playwright,expect
import sys
port,_,notice,cookie=[sys.stdin.readline().strip() for i in range(4)]
connector=sys.argv[1:]==['connector']
creation=sys.argv[1:]==['creation']
trace=sys.argv[1:]==['trace']
release_path='/api/business-objects/Warehouse/release'
class Proxy(SimpleHTTPRequestHandler):
 """只转发至测试进程端口，禁止打印会话与请求正文。"""
 def log_message(self,*a):pass
 def do_PUT(self):
  """仅测试本次工作台的实际发布操作，不开放任意写入代理。"""
  if not creation or self.path!=release_path or self.headers.get('Cookie')!='JSESSIONID='+cookie:
   return self.send_error(403)
  self.relay(self.rfile.read(int(self.headers['Content-Length'])))
 def do_GET(self):
  """静态资源来自本次构建，仅转发到测试进程提供的本地端口。"""
  if not self.path.startswith(('/api/','/bff/')):return super().do_GET()
  self.relay(None)
 def relay(self,body):
  """透传 CSRF、会话和租户版本，不伪造授权或接口结果。"""
  req=Request('http://127.0.0.1:'+port+self.path,method=self.command,data=body,headers={k:v for k,v in self.headers.items() if k.lower() in ('cookie','x-tenant-context-version','accept','content-type','x-csrf-token','x-xsrf-token')})
  try:res=urlopen(req,timeout=15)
  except HTTPError as er:res=er
  with res:
   self.send_response(res.status);self.send_header('Content-Type',res.headers.get('Content-Type','application/json'));self.end_headers();self.wfile.write(res.read())
with ThreadingHTTPServer(('127.0.0.1',0),partial(Proxy,directory=Path(__file__).resolve().parents[1]/'.local'/'studio-canvas-web')) as server,sync_playwright() as p:
 Thread(target=server.serve_forever,daemon=True).start()
 base='http://127.0.0.1:'+str(server.server_port)
 browser=p.chromium.launch(channel='msedge')
 ctx=browser.new_context();ctx.add_cookies([dict(name='JSESSIONID',value=cookie,url=base)])
 page=ctx.new_page();errors=[];page.on('pageerror',lambda ex:errors.append(str(ex)[:100]))
 page.set_viewport_size(dict(width=1440,height=1150))
 page.on('response',lambda r:print('http',r.status,r.url.split('?')[0].split('/')[-1][:30]) if r.status>=400 else None)
 if sys.argv[1:]==['queue']:
  # 使用真实审批签发后的作业，检查每类待办和四个只读审计字段。
  page.goto(base+'/#/warehousing/inbound-workbench',wait_until='domcontentloaded')
  row=page.locator('.main-content .queue-item').filter(has_text='T-'+notice.replace('-',''))
  pending=row.locator('.preparation-list')
  expect(pending).to_be_visible(timeout=30000)
  for label in ('待质检','待计量','待收货准备'):
   expect(pending.locator('.el-tag').filter(has_text=label)).to_be_visible()
  expect(pending.locator('.detail-audit-item')).to_have_count(12)
  evidence=Path(__file__).resolve().parents[1]/'.local'/'studio-canvas-evidence'
  evidence.mkdir(exist_ok=True)
  pending.screenshot(path=str(evidence/'pending-receipt.png'))
  for width in (1440,960,390):
   page.set_viewport_size(dict(width=width,height=950))
   for dark in (False,True):
    page.evaluate("v=>document.documentElement.classList.toggle('dark',v)",dark)
    info=pending.evaluate("""el=>{const h=el.closest('.main-content'),s=getComputedStyle(h),p=getComputedStyle(el);return [h.className,s.borderWidth,s.borderRadius,s.margin,s.padding,p.gap,p.padding,el.scrollWidth-el.clientWidth,h.scrollWidth-h.clientWidth]}""")
    print(width,dark,info,flush=True)
    assert max(info[-2:])<=2
  for gap in (0,8,24):
   assert pending.evaluate("""(el,gap)=>{const h=el.closest('.main-content');h.style.setProperty('--app-section-gap',gap+'px');h.style.setProperty('--app-content-padding','13px');return getComputedStyle(el).gap===gap+'px'&&getComputedStyle(el.closest('.queue-item')).paddingTop==='13px'}""",gap)
  assert not errors,errors
  print('PASS',flush=True)
  browser.close()
  server.shutdown()
  sys.exit(0)
 if connector:
  # 使用隔离平台账号，真实订阅来自测试装配，整个代理仅允许读取。
  page.goto(base+'/#/platform/events',wait_until='domcontentloaded')
  page.locator('.event-tree-label').filter(has_text='入库收货已过账').first.click(timeout=30000)
  card=page.locator('.main-content .event-connector')
  expect(card).to_be_visible(timeout=15000)
  expect(card).to_contain_text('ISOLATED_RECEIPT_HMAC_SHA256_V1')
  expect(card).to_contain_text('无待核验请求')
  evidence=Path(__file__).resolve().parents[1]/'.local'/'studio-canvas-evidence'
  evidence.mkdir(exist_ok=True)
  card.screenshot(path=str(evidence/'receipt-connector.png'))
  for width in (1440,960,390):
   page.set_viewport_size(dict(width=width,height=950))
   for dark in (False,True):
    page.evaluate("v=>document.documentElement.classList.toggle('dark',v)",dark)
    info=card.evaluate("""el=>{const h=el.closest('.main-content'),s=getComputedStyle(h),p=getComputedStyle(el.closest('.event-workspace-stack'));return [h.className,s.borderWidth,s.borderRadius,s.margin,s.padding,p.gap,p.padding,h.scrollWidth-h.clientWidth]}""")
    print(width,dark,info,flush=True)
    assert info[-1]<=2
  # 全局区块间距和内边距须传递到实际事件工作区。
  for gap in (0,8,24):
   assert card.evaluate("""(el,gap)=>{const h=el.closest('.main-content'),w=el.closest('.event-workspace-stack');h.style.setProperty('--app-section-gap',gap+'px');h.style.setProperty('--app-content-padding','13px');return getComputedStyle(w).gap===gap+'px'&&getComputedStyle(el.closest('.event-topology')).paddingTop==='13px'}""",gap)
  assert not errors,errors
  print('PASS',flush=True)
  browser.close()
  server.shutdown()
  sys.exit(0)
 page.goto(base+'/#/business-objects/workbench?type='+('Warehouse' if creation or trace else 'BulkInboundReceipt'),wait_until='domcontentloaded')
 host=page.locator('.main-content .object-studio')
 expect(host).to_be_visible(timeout=30000)
 evidence=Path(__file__).resolve().parents[1]/'.local'/'studio-canvas-evidence'
 evidence.mkdir(exist_ok=True)
 shell=page.locator('.main-content .journey-shell')
 menu=host.locator('.studio-menu .el-button')
 expect(host.locator('.task-list')).to_be_visible()
 if not trace:
  expect(host.locator('.task-list').get_by_role('button',name='设置同步创建' if creation else '设置到场登记',exact=True)).to_be_visible(timeout=15000)
  shell.screenshot(path=str(evidence/('warehouse.png' if creation else 'notice.png')))
  task=host.locator('.task-list').get_by_role('button',name='设置同步创建' if creation else '配置审批',exact=True)
  task.click(timeout=15000)
  board=host.locator('.relation-canvas')
  expect(board).to_be_visible()
  expect(board.locator('[data-node="root"]')).to_be_visible()
  # 水平线的包围框高度为零。检查 SVG 可见性及真实路径长度，避免将已绘制的水平连线误判为隐藏。
  expect(board.locator('.wires')).to_be_visible()
  assert board.locator('.wires path[stroke]').evaluate_all('paths=>paths.length>0&&paths.every(path=>path.getTotalLength()>0)')
  shell.screenshot(path=str(evidence/('warehouse-board.png' if creation else 'notice-board.png')))
  if creation:
   expect(host.locator('.creation-plan')).to_be_visible()
   expect(host.locator('.operation-plan')).not_to_be_visible()
   board.locator('[data-node="parallel"]').click()
   expect(host.locator('.operation-plan')).to_be_visible()
   board.locator('[data-node="creation"]').click()
   expect(host.locator('.creation-plan')).to_be_visible()
  else:
   expect(host.get_by_role('button',name='保存并发布绑定',exact=True)).to_be_visible()
   expect(host.locator('.studio-runtime')).not_to_be_visible()
   expect(host.locator('.business-object-binding')).to_have_count(1)
   shell.screenshot(path=str(evidence/'approval.png'))
   handle=board.locator('.node').filter(has=page.locator('[data-node="flow"]')).locator('.grip')
   box=handle.bounding_box()
   page.mouse.move(box['x']+4,box['y']+4);page.mouse.down();page.mouse.move(box['x']+32,box['y']+6,steps=5);page.mouse.up()
   assert handle.bounding_box()['x']>box['x']+10
   board.get_by_text('复位',exact=True).click()
   expect(board.locator('[data-node="arrival"]')).to_be_visible()
   board.locator('[data-node="arrival"]').click()
   expect(host.locator('.studio-runtime')).to_be_visible()
   # 现场动作仍保留。给到场作业连接三个不同的待办，不真实提交配置。
   for n,title in enumerate(['入库质检单','入库计量单','入库单']):
    board.locator('.draft-tools .el-select').click()
    page.get_by_role('option',name=title,exact=True).click()
    board.get_by_text('＋ 添加节点',exact=True).click()
    board.locator('.source-port').drag_to(board.locator('.draft-port'))
    expect(board.locator('[data-node="branch%d"]'%n)).to_be_visible()
   expect(board.get_by_text('待质检任务',exact=True)).to_be_visible()
   expect(board.get_by_text('待计量任务',exact=True)).to_be_visible()
   expect(board.get_by_text('收货准备待办',exact=True)).to_be_visible()
   shell.screenshot(path=str(evidence/'inbound-tasks.png'))
   board.get_by_text('业务协作',exact=True).click()
   board.locator('[data-node="flow"]').click()
   board.get_by_text('数据关系',exact=True).click()
   expect(board.get_by_text('司机信息',exact=True)).to_be_visible()
   board.get_by_text('业务协作',exact=True).click()
   for width in (1440,960,390):
    page.set_viewport_size(dict(width=width,height=950))
    assert host.evaluate('el=>el.scrollWidth-el.clientWidth')<=2
   page.set_viewport_size(dict(width=1440,height=950))
   writes=[]
   def observe(req):
    if req.method not in ('GET','HEAD','OPTIONS'):writes.append(req.method)
   page.on('request',observe)
   shell.get_by_text('下一步 · 模拟运行',exact=True).click()
   sample=shell.locator('.scenario-preview')
   sample.get_by_text('开始预演',exact=True).click()
   expect(sample.locator('.el-timeline')).to_contain_text('自动签发')
   sample.get_by_text('驳回',exact=True).click()
   sample.get_by_text('开始预演',exact=True).click()
   expect(sample.locator('.el-timeline')).to_contain_text('取消通知')
   assert not writes,writes
   page.remove_listener('request',observe)
   shell.get_by_text('下一步 · 检查发布',exact=True).click()
   expect(host.locator(':scope > .object-contract-sections > .el-alert').first).to_be_visible()
 shell.locator('.journey-areas').get_by_text('对象定义',exact=True).click()
 host.locator('.studio-menu').get_by_text('更多对象定义',exact=True).click()
 expect(menu).to_have_count(11)
 for i in ([4] if trace else range(11)):
  menu.nth(i).click()
  expect(host.locator(':scope > .object-contract-sections > h3')).to_have_text(menu.nth(i).inner_text())
  # 只在入仓样例核对真实授权目录与状态声明，搜索不应发出配置写请求。
  if not creation and not trace and menu.nth(i).inner_text().strip()=='能力关联':
   query=host.get_by_placeholder('按操作、契约、使用方或实例搜索')
   expect(query).to_be_visible()
   query.fill('inboundNoticeApproval')
   expect(host.get_by_text('inboundNoticeApproval',exact=True).first).to_be_visible()
   expect(host.get_by_text('BulkInboundReceipt.issue @3',exact=True).first).to_be_visible()
   query.fill('no-such-contract-123456')
   expect(host.get_by_text('inboundNoticeApproval',exact=True)).to_have_count(0)
   query.clear()
   host.screenshot(path=str(evidence/'capability-directory.png'))
  if not creation and not trace and menu.nth(i).inner_text().strip()=='对象关系':
   expect(host.locator(':scope > .object-contract-sections .vxe-table:visible').get_by_text('BulkInboundTask.create_from_notice',exact=True).first).to_be_visible()
  if not creation and not trace and menu.nth(i).inner_text().strip()=='生命周期':
   for state in ('ISSUED','CANCELLED'):
    expect(host.locator(':scope > .object-contract-sections .vxe-table:visible').get_by_text(state,exact=True).first).to_be_visible()
   host.screenshot(path=str(evidence/'declared-states.png'))
  if trace:
   panel=host.locator('.operation-plan')
   panel.locator('.vxe-table').get_by_role('button',name='链路追踪',exact=True).first.click(timeout=15000)
   expect(panel.locator('.el-timeline-item')).to_have_count(2)
   expect(panel.locator('.el-timeline')).to_contain_text('DONE')
  elif i==1 and creation:
   editor=host.locator('.creation-plan')
   expect(editor.locator('.el-steps')).to_be_visible(timeout=15000)
   editor.locator('input[maxlength="16"]').fill('-UI')
   editor.locator('.vxe-body--row').filter(has_text='remarks').locator('.el-select').first.click()
   page.get_by_role('option',name='name · TEXT',exact=True).click()
   # 保留同步创建草稿，拖出第一条分支，使用同一次确认提交两类配置。
   shell.locator('.journey-areas').get_by_text('场景配置',exact=True).click()
   shell.get_by_role('button',name='打开关系画布',exact=True).click()
   board.locator('.draft-tools .el-select').click()
   page.get_by_role('option').first.click()
   board.get_by_text('＋ 添加节点',exact=True).click()
   board.locator('.source-port').drag_to(board.locator('.draft-port'))
   expect(board.locator('[data-node="branch0"]')).to_be_visible()
   shell.screenshot(path=str(evidence/'connected.png'))
   expect(editor).not_to_be_visible()
   parallel=host.locator('.operation-plan')
   expect(parallel).to_be_visible()
   for suffix in ['-WEB1','-WEB2']:
    if suffix=='-WEB2':parallel.locator('.operation-branches button').last.click()
    parallel.locator('input[maxlength="16"]').fill(suffix)
    if suffix=='-WEB1':
     parallel.locator('.el-switch').first.click()
    else:
     parallel.locator('.stage-picker .el-radio-button').nth(1).click()
   expect(parallel.get_by_text('上一等级命中分支全部成功后执行',exact=True)).to_be_visible()
   expect(parallel.locator('.operation-branches button')).to_have_count(3)
   # 两个不同来源触发器与同步创建共用一次服务端提交。
   triggers=parallel.locator('.operation-tools .el-radio-button')
   triggers.nth(1).click()
   parallel.locator('.operation-branches button').last.click()
   parallel.locator('input[maxlength="16"]').fill('-EDIT')
   shell.locator('.journey-areas').get_by_text('检查与发布',exact=True).click()
   publish=host.get_by_role('button',name='统一发布',exact=True)
   expect(publish).to_be_enabled()
   shell.screenshot(path=str(evidence/'release.png'))
   publish.click()
   page.locator('.el-message-box .el-button').first.click()
   expect(publish).to_be_enabled()
   publish.click()
   with page.expect_response(lambda res:res.url.endswith(release_path) and res.request.method=='PUT') as saved:
    page.locator('.el-message-box .el-button--primary').click()
   assert saved.value.status==200,saved.value.status
   body=saved.value.request.post_data_json
   assert {item['trigger'] for item in body['operations']}=={'create','update'} and body['creation']['target']=='StorageArea'
   expect(host.locator('p').filter(has_text='已生效 ·')).to_have_count(2)
   shell.locator('.journey-areas').get_by_text('对象定义',exact=True).click()
   menu.nth(1).click()
   expect(parallel.get_by_text('已启用 r0',exact=True)).to_be_visible()
   triggers.first.click()
   expect(parallel.get_by_text('已启用 r0',exact=True)).to_be_visible()
   expect(parallel.locator('.operation-branches button')).to_have_count(3)
  elif i==1:
   host.locator('.task-switch').get_by_text('从通知单登记到场',exact=True).click()
   expect(host.get_by_role('button',name='保存并发布绑定',exact=True)).not_to_be_visible()
   expect(host.locator('.studio-runtime .el-steps')).to_be_visible()
   host.locator('.studio-runtime .el-radio-button').nth(2).click()
   expect(host.locator('.studio-runtime .el-select').first).to_be_visible()
   assert host.locator('.studio-runtime .el-button').filter(has_text='应用编排').is_disabled()
   expect(host.get_by_text('入库作业字段映射',exact=True)).to_be_visible()
   host.screenshot(path=str(evidence/'inbound-mapping.png'))
   host.locator('.studio-runtime .el-radio-button').first.click()
   runtime=host.locator('.studio-runtime')
   runtime.get_by_placeholder('输入单号或部分单号后查询').fill('AP-IN-001')
   with page.expect_response(lambda res:'/api/bulk-inbound-notices?' in res.url) as found:
    runtime.locator('.el-input-group__append button').click()
   assert found.value.ok,found.value.status
   expect(runtime.get_by_text('AP-IN-001',exact=True).first).to_be_visible()
   expect(runtime.locator('.el-loading-mask')).to_have_count(0)
   host.screenshot(path=str(evidence/'arrival.png'))
  print('section',i,flush=True)
 menu.nth(0).click()
 host.locator('.studio-menu').get_by_text('更多对象定义',exact=True).click()
 for width in (1440,960,390):
  page.set_viewport_size(dict(width=width,height=900))
  for dark in (False,True):
   page.evaluate("v=>document.documentElement.classList.toggle('dark',v)",dark)
   info=host.evaluate("""el=>{let h=el.closest('.main-content'),p=getComputedStyle(el),a=getComputedStyle(h);return [h.className,a.borderWidth,a.borderRadius,a.margin,a.padding,p.gap,p.padding,p.borderRadius,el.scrollWidth-el.clientWidth]}""")
   print(width,dark,info,flush=True)
   assert info[-1]<=2
 for gap in (0,8,24):
  assert host.evaluate("""(el,gap)=>{let h=el.closest('.main-content');h.style.setProperty('--app-section-gap',gap+'px');h.style.setProperty('--app-content-padding','13px');let s=getComputedStyle(el);return s.gap===gap+'px'&&s.paddingTop==='13px'}""",gap)
 if not creation and not trace:
  # 使用另一页面读取真实能力目录，避免影响当前未发布的编排草稿。
  directory=ctx.new_page()
  directory.on('pageerror',lambda ex:errors.append(str(ex)[:100]))
  directory.goto(base+'/#/business-objects/workbench',wait_until='domcontentloaded')
  directory.get_by_role('button',name='能力目录',exact=True).click(timeout=30000)
  expect(directory.get_by_text('WORKFLOW',exact=True).first).to_be_visible(timeout=15000)
  expect(directory.get_by_text('RELIABLE_EVENTS',exact=True)).to_have_count(0)
  directory.screenshot(path=str(evidence/'standalone-directory.png'))
  directory.close()
 assert not errors,errors
 print('PASS',flush=True)
 browser.close()
 server.shutdown()
