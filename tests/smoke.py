"""Run on a disposable Android worker. Only the temporary copy connects to a loopback fixture."""
import hashlib, json, re, shutil, subprocess, tempfile, threading, time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from xml.etree import ElementTree

root = Path(__file__).resolve().parents[1]
svg_paths = [el.get('d') for el in ElementTree.parse(root/'docs/favicon.svg').findall('{http://www.w3.org/2000/svg}path')]
logo_paths = [el.get('{http://schemas.android.com/apk/res/android}pathData') for el in ElementTree.parse(root/'app/src/main/res/drawable/icon.xml').findall('path')]
assert svg_paths and svg_paths == logo_paths, (svg_paths, logo_paths)
def machine(i, name, state, automatic=False):
    return dict(id='m_'+str(i), name=name, state=state, template=dict(id='agent-browser'),
                autoSuspendAfterSeconds=300, autoSuspendedAt="2026-12-14T00:00:00Z" if automatic else None,
                spec=dict(vcpus=4, memMiB=8192, persistentDiskGiB=40))
main = machine(1, 'cloud-main','suspended', True)
other = machine(2,'dev-02','stopped')
changes = []
finish_pause = threading.Event()
deletion = dict(id='op_delete',machineId=other['id'],type='delete',state='running')
monitor = []
update_state = dict(checks=0, downloaded=False, advertise_new=False)
auth_state = dict(polls=0)
fake_apk = b'PK\x03\x04' + b'boxmanager-update-fixture' * 1024
fake_sha256 = hashlib.sha256(fake_apk).hexdigest()

class Fixture(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def reply(self, data, status=200):
        body=json.dumps(data).encode()
        self.send_response(status)
        self.send_header('Content-Length',str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        if self.path == '/v1/operations/op_delete':
            other.update(state='deleted')
            deletion.update(state='succeeded')
            return self.reply(deletion)
        if self.path.endswith('/metrics'):
            monitor.append(self.path)
            if self.path == '/v1/machines/m_2/metrics':
                return self.reply(dict(metrics=[]))
            assert self.path == '/v1/machines/m_1/metrics'
            if len(monitor) == 3:
                return self.reply(dict(error=dict(code='metrics_unavailable')), status=503)
            now = datetime.now(timezone.utc)
            samples = [dict(timestamp=(now-timedelta(seconds=30*(9-i))).isoformat(),
                            cpuUsedPct=cpu, cpuCount=4, memUsed=mem*2**20,
                            memTotal=8*2**30, diskTotal=40*2**30)
                       for i,(cpu,mem) in enumerate(zip(
                           [12,18,8,42,27,81,54,28,46,32.5],
                           [2400,2600,2480,2640,2820,3500,3700,3290,3140,3072]))]
            samples[-2].update(netInBytesPerSec=1310720, netOutBytesPerSec=24576,
                               diskReadBytesPerSec=3145728, diskWriteBytesPerSec=0)
            if main['state']=='running':
                samples[-1]['diskUsed']=12*2**30
            return self.reply(dict(metrics=samples))
        if self.path == '/releases/latest':
            update_state['checks'] += 1
            if not update_state['advertise_new']:
                return self.reply(dict(tag_name='v1.5', name='InstaBox 1.5', body='', html_url=f'http://127.0.0.1:{port}/releases/tag/v1.5', assets=[]))
            return self.reply(dict(
                tag_name='v9.9',
                name='InstaBox 9.9 · Android',
                body='测试自动更新内容：修复细节并支持 GitHub Releases 增量升级。',
                html_url=f'http://127.0.0.1:{port}/releases/tag/v9.9',
                assets=[dict(
                    name='InstaBox-9.9.apk',
                    size=len(fake_apk),
                    digest='sha256:' + fake_sha256,
                    browser_download_url=f'http://127.0.0.1:{port}/releases/download/v9.9/InstaBox-9.9.apk'
                )]
            ))
        if self.path == '/releases/download/v9.9/InstaBox-9.9.apk':
            update_state['downloaded'] = True
            self.send_response(200)
            self.send_header('Content-Length', str(len(fake_apk)))
            self.end_headers()
            self.wfile.write(fake_apk)
            return
        if self.path == '/v1/usage':
            return self.reply(dict(cost=dict(periodStart='2026-12-01T00:00:00Z',
                    ratedUntil='2026-12-14T10:00:00Z', costUSD=2.48, allowanceUSD=12,
                    creditRemainingUSD=9.52, overageUSD=0, vcpuUSD=1.12, memUSD=1.283,
                    storageUSD=.072, egressUSD=.005)))
        if self.path == '/v1/me':
            return self.reply(dict(name='云端用户', login='demo', email='demo@example.com',
                    org=dict(name='个人空间',tier='pro'), alwaysOnAllowed=True))
        if '?' in self.path:
            if 'cursor=' in self.path: return self.reply(dict(machines=[main],nextCursor=None))
            return self.reply(dict(machines=[] if other['state']=='deleted' else [other],nextCursor='next'))
        self.reply(main if self.path.endswith('m_1') else other)
    def do_DELETE(self):
        assert self.path == '/v1/machines/m_2'
        assert self.headers.get('Idempotency-Key') and self.headers.get('X-Confirm-Delete') == 'm_2'
        changes.append((other['name'],'delete'))
        self.reply(deletion,202)
    def do_POST(self):
        body=json.loads(self.rfile.read(int(self.headers.get('Content-Length',0))) or b'{}')
        if self.path.endswith('/device'):
            return self.reply(dict(deviceCode='test',userCode='TEST',interval=2,verificationUri='https://auth.instabox.sh'))
        if self.path.endswith('/token'):
            auth_state['polls'] += 1
            if auth_state['polls'] == 1:
                return self.reply(dict(error=dict(code='authorization_pending')), status=400)
            return self.reply(dict(accessToken='fixture',refreshToken='fixture'))
        assert self.headers.get('Idempotency-Key')
        box=main if '/m_1' in self.path else other
        action=self.path.split('/')[-1]
        if self.command=='PATCH':
            assert body=={'autoSuspendAfterSeconds':360}
            box.update(body)
            action='idle'
        else:
            assert action in ('wake','suspend','resume','start')
            if action=='suspend': assert finish_pause.wait(18)
            box.update(state='suspended' if action=='suspend' else 'running',autoSuspendedAt=None)
        changes.append((box['name'],action))
        self.reply({})
    do_PATCH=do_POST

def adb(*args):
    return subprocess.check_output(['adb',*map(str,args)],timeout=30)
def screen():
    adb('shell','uiautomator','dump','/sdcard/screen.xml')
    return ElementTree.fromstring(adb('exec-out','cat','/sdcard/screen.xml'))
def find(title, tap=True):
    for _ in range(8):
        ui=screen()
        for item in ui.iter('node'):
            if title in (item.get('text','').strip(),item.get('content-desc','').strip()):
                if tap:
                    x,y,X,Y=map(int,re.findall(r'\d+',item.get('bounds')))
                    adb('shell','input','tap',(x+X)//2,(y+Y)//2)
                    time.sleep(.45)
                return
        time.sleep(.4)
    raise AssertionError((title,[i.get('text') for i in ui.iter('node') if i.get('text')]))
server=ThreadingHTTPServer(('127.0.0.1',0),Fixture)
port=server.server_port
threading.Thread(target=server.serve_forever,daemon=True).start()
with tempfile.TemporaryDirectory() as tmp:
    work=Path(tmp)/'app'
    shutil.copytree(root,work,ignore=shutil.ignore_patterns('out','.git','.gradle','build','app/build'))
    for name,old,new in [('app/src/main/java/me/cloudmain/boxmanager/Api.java','https://api.instabox.sh',f'http://127.0.0.1:{port}'),
                         ('app/src/main/java/me/cloudmain/boxmanager/Updater.kt','https://api.github.com/repos/xyzxiaoma/instabox-mobile/releases/latest',f'http://127.0.0.1:{port}/releases/latest'),
                         ('app/src/main/AndroidManifest.xml','usesCleartextTraffic="false"','usesCleartextTraffic="true"')]:
        f=work/name
        assert old in f.read_text()
        f.write_text(f.read_text().replace(old,new))
    import os
    env=os.environ.copy()
    signing=Path(env.get('SIGNING_DIR', str(Path.home()/'box-manager-signing')))
    if not (signing/'release.p12').exists():
        signing=Path(tmp)/'signing'
        signing.mkdir()
        (signing/'pass').write_text('smoketest\n')
        subprocess.run(['keytool','-genkeypair','-v','-keystore',str(signing/'release.p12'),
                        '-storetype','PKCS12','-storepass','smoketest','-keypass','smoketest',
                        '-alias','smoke','-keyalg','RSA','-keysize','2048','-validity','30',
                        '-dname','CN=InstaBox Smoke'],check=True)
        env['SIGNING_DIR']=str(signing)
    subprocess.run(['bash','build.sh'],cwd=work,env=env,check=True)
    adb('reverse',f'tcp:{port}',f'tcp:{port}')
    package='me.cloudmain.boxmanager'
    subprocess.run(['adb','uninstall',package],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    adb('install','--no-incremental','-r',work/'out/InstaBox.apk')
    adb('shell','pm','clear',package)
    def launch(): adb('shell','am','start','-W','-n',package+'/.MainActivity')
    launch()
    find('使用 InstaBox 登录',False)
    (root.parent/'login-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    find('使用 InstaBox 登录')
    find('复制授权码',False)
    (root.parent/'auth-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    find('唤醒',False)
    find('cloud-main')
    find('32.5%',False)
    assert '历史采样' in adb('exec-out','cat','/sdcard/screen.xml').decode()
    adb('shell','input','keyevent','BACK')
    find('dev-02')
    find('近 5 分钟暂无采样。查看详情不会唤醒服务器。',False)
    find('返回服务器列表')
    assert changes == [] and monitor == ['/v1/machines/m_1/metrics','/v1/machines/m_2/metrics']
    find('唤醒')
    find('暂停',False)
    (root.parent/'manager-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    find('cloud-main')
    find('监控服务暂不可用，请稍后刷新',False)
    find('刷新监控')
    find('32.5%',False)
    find('37.5%',False)
    find('12.0 GiB / 40.0 GiB  ·  30.0%',False)
    find('1.3 MiB/s  /  24.0 KiB/s',False)
    (root.parent/'details-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    find('返回服务器列表')
    find('花费')
    find('$2.48',False)
    find('$9.52',False)
    find('$0.0050',False)
    (root.parent/'cost-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    find('个人中心')
    find('PRO',False)
    find('demo@example.com',False)
    (root.parent/'profile-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    update_state['advertise_new'] = True
    find('检查更新')
    find('发现新版本',False)
    find('立即更新')
    find('去开启权限',False)
    assert update_state['downloaded'], 'APK was not downloaded'
    find('取消')
    update_state['advertise_new'] = False
    find('云服务器')
    find('暂停')
    find('取消')
    assert changes==[('cloud-main','wake')]
    find('暂停')
    find('确认暂停')
    find('暂停中',False)
    labels = [i.get('text') for i in screen().iter('node')]
    assert 'cloud-main' in labels and 'dev-02' in labels and labels.count('删除') == 1, labels
    (root.parent/'pause-demo.png').write_bytes(adb('exec-out','screencap','-p'))
    finish_pause.set()
    find('恢复')
    find('5 分钟  ›')
    find('6 分钟')
    find('保存')
    find('6 分钟  ›',False)
    adb('shell','input','swipe',350,1000,350,250,400)
    find('启动')
    find('运行中 2  ·  待机 0  ·  共 2 台',False)
    find('删除')
    find('删除 dev-02？',False)
    find('取消')
    assert changes==[('cloud-main',x) for x in ('wake','suspend','resume','idle')]+[('dev-02','start')]
    find('删除')
    find('确认删除')
    find('运行中 1  ·  待机 0  ·  共 1 台',False)
    assert changes.count(('dev-02','delete')) == 1 and other['state']=='deleted'
    assert all(i.get('text') not in ('dev-02','删除') for i in screen().iter('node'))
    adb('shell','am','force-stop',package)
    launch()
    find('6 分钟  ›',False)
    find('个人中心')
    find('退出登录')
    find('退出')
    find('使用 InstaBox 登录',False)
    print('PASS: pagination, metrics, back, wake, cancel, inline suspend, resume, idle, start, protected main, delete, update, session, logout')
