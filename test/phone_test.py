"""Drives the real app on an Android 12 emulator with made-up people. Never uses real numbers and never calls 1669."""
import os, re, subprocess, time
from datetime import datetime, timedelta
import xml.etree.ElementTree as ET

PKG = 'com.tas.seniorphone'
OUT = 'shots'
os.makedirs(OUT, exist_ok=True)
N1, N2, N3, N4, STRANGER = '0800000001', '0800000002', '0800000003', '0800000004', '0899999999'
results = []
PART = int(os.environ.get('PART', '0'))  # the tests run on two phones at once: 1 calls, 2 battery, medicine, settings; 0 runs everything
section = 0


def adb(*a, ok=True, t=60):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, timeout=t)
    if r.returncode and a[0] in ('push', 'install', 'reboot'): raise RuntimeError(f'adb {a[0]}: {r.stderr[-300:]}')
    if a[0] == 'emu' and 'KO' in r.stdout and a[2] == 'call': raise RuntimeError(f'{a}: {r.stdout}')
    return (r.stdout + (r.stderr if not ok else '')).strip()


def sh(c, t=60): return adb('shell', c, t=t)


def shot(name):
    with open(f'{OUT}/{name}.png', 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)


def nodes():
    for _ in range(6):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml')
        x = sh('cat /sdcard/u.xml')
        if '<hierarchy' in x:
            try: return list(ET.fromstring(x[x.index('<?xml'):]).iter('node'))
            except (ET.ParseError, ValueError): pass
        time.sleep(1)
    return []


def find(text, clickable=False):
    for n in nodes():
        if text in n.get('text', '') or text in n.get('content-desc', ''):
            if clickable and n.get('clickable') != 'true': continue
            return [int(v) for v in re.findall(r'\d+', n.get('bounds'))]


def wait(text, sec=12, clickable=False):
    end = time.time() + sec
    while time.time() < end:
        b = find(text, clickable)
        if b: return b
        time.sleep(.5)


def tap(text, hold=0, sec=12):
    b = wait(text, sec, True)
    if not b: raise AssertionError('not on screen: ' + text)
    time.sleep(.8)  # the app ignores taps right after a page changes
    x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    sh(f'input swipe {x} {y} {x} {y} {hold}' if hold else f'input tap {x} {y}')


def calls():
    """Live calls that Telecom reports."""
    x = sh('dumpsys telecom')
    x = x[x.index('mCalls:'):] if 'mCalls:' in x else ''
    out = []
    for l in x.splitlines()[1:]:
        if re.match(r'\s*m[A-Z]\w+:', l): break
        if 'TC@' in l and 'DISCONNECTED' not in l and re.search(r'ACTIVE|DIALING|CONNECTING|RINGING|ON_HOLD|NEW', l): out.append(l.strip()[:160])
    return out


def until(f, sec=12):
    end = time.time() + sec
    while time.time() < end:
        if f(): return True
        time.sleep(.5)
    return False


def check(name, f):
    if section and PART and section != PART: return
    try:
        r = f()
        good = r is None or bool(r)
        note = ''
    except Exception as e:
        good, note = False, f'{type(e).__name__}: {e}'
    results.append((good, name, note))
    print(('PASS ' if good else 'FAIL ') + name, note, flush=True)
    if not good: shot('FAIL-' + re.sub(r'\W+', '-', name)[:50])
    return good


def prefs(more=(), hold=(1,), **extra):
    p = {'light': False, 'autoSpeaker': True, 'speakCaller': True, 'speakBattery': False, 'real1669': False, 'stayOn': False}
    rows = ''
    for i, (n, num) in enumerate([('หนึ่ง', N1), ('สอง', N2), ('สาม', N3), ('สี่', N4)]):
        rows += f'<string name="name{i}">{n}</string><string name="num{i}">{num}</string><boolean name="hold{i}" value="{str(i in hold).lower()}"/><boolean name="on{i}" value="true"/><boolean name="more{i}" value="{str(i in more).lower()}"/>'
    p.update(extra)
    for k, v in p.items():
        rows += f'<boolean name="{k}" value="{str(v).lower()}"/>' if isinstance(v, bool) else f'<string name="{k}">{v}</string>' if isinstance(v, str) else f'<int name="{k}" value="{v}"/>'
    with open('/tmp/senior.xml', 'w') as f:
        f.write(f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>{rows}</map>\n')
    sh(f'am force-stop {PKG}')
    d = f'/data/data/{PKG}/shared_prefs'
    adb('push', '/tmp/senior.xml', '/data/local/tmp/senior.xml')
    sh(f'mkdir -p {d}; cp /data/local/tmp/senior.xml {d}/senior.xml; chown -R $(stat -c %u:%g /data/data/{PKG}) {d}; chmod 660 {d}/senior.xml; restorecon -R /data/data/{PKG}')


def home():
    sh('input keyevent WAKEUP; wm dismiss-keyguard; input keyevent HOME')
    assert wait('โทรหา หนึ่ง'), 'home page did not open'


def hang_all():
    for _ in range(4):
        if not calls(): break
        sh('input keyevent ENDCALL'); time.sleep(2)
    for n in (N1, N2, N3, N4, STRANGER): adb('emu', 'gsm', 'cancel', n)
    if not until(lambda: not calls(), 8): print('LEFT OVER', calls(), adb('emu', 'gsm', 'list'))
    time.sleep(3)


def holds(role):
    x = sh('dumpsys role'); i = x.find('android.app.role.' + role + '\n')
    if i < 0: print(x[:1500])
    return PKG in x[i:i + 200]


def crashed():
    return [l for l in adb('logcat', '-d', '-b', 'crash').splitlines() if PKG in l]


adb('root'); time.sleep(3); adb('wait-for-device')
sh('wm size 720x1600; wm density 320; settings put system screen_off_timeout 600000; locksettings set-disabled true')
print(adb('install', '-r', '-g', 'app/build/outputs/apk/debug/app-debug.apk', ok=False))
sh(f'am start -n {PKG}/.HomeActivity')
check('first run shows a setup button', lambda: wait('เริ่มตั้งค่า'))
shot('00-first-run')


def import_setup():
    import json, struct, zipfile, zlib
    def png(rgb):
        raw = b''.join(b'\0' + bytes(rgb) * 64 for _ in range(64))
        c = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d))
        return b'\x89PNG\r\n\x1a\n' + c(b'IHDR', struct.pack('>IIBBBBB', 64, 64, 8, 2, 0, 0, 0)) + c(b'IDAT', zlib.compress(raw)) + c(b'IEND', b'')
    def make(name, people, photo):
        with zipfile.ZipFile('/tmp/' + name, 'w') as z:
            z.writestr('setup.json', json.dumps({'people': people}))
            if photo: z.writestr('photo0.jpg', png(photo))
        adb('push', '/tmp/' + name, '/sdcard/Download/' + name)
        sh(f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/{name}')
    def pick(name):
        for _ in range(6):
            if find('นำเข้าไฟล์ตั้งค่า', True): break
            sh('input swipe 360 1200 360 700 400')
        tap('นำเข้าไฟล์ตั้งค่า')
        b = wait(name, 8)
        if not b:
            tap('Show roots'); tap('Downloads'); b = wait(name, 10)
        assert b, 'file not shown in the picker'
        sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(5)
    def saved():
        x = sh(f'cat /data/data/{PKG}/shared_prefs/senior.xml')
        return {k: (re.search(rf'name="{k}">([^<]*)<', x) or [0, ''])[1] for k in ('name0', 'num0', 'name1', 'num1', 'pic0', 'pic1')}
    def pics(): return sorted(f for f in sh(f'ls /data/data/{PKG}/files').split() if f.startswith('photo'))
    make('family-setup.zip', [{'name': 'นำเข้าหนึ่ง', 'number': N1}, {'name': 'นำเข้าสอง', 'number': N2, 'hold': True, 'more': True}], (200, 40, 40))
    make('broken-setup.zip', [{'name': 'ผิด', 'number': N3}, {'name': 'เบอร์เสีย', 'number': '12'}], (40, 40, 200))
    make('nophoto-setup.zip', [{'name': 'คนใหม่', 'number': N4}], None)
    tap('เริ่มตั้งค่า')
    assert wait('ตั้งรหัสผู้ดูแล')
    boxes = [n for n in nodes() if n.get('class') == 'android.widget.EditText']
    for n in boxes:
        b = [int(v) for v in re.findall(r'\d+', n.get('bounds'))]
        sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep 1; input text 135790')
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent BACK')
    tap('ตกลง')
    assert wait('ตั้งค่าเครื่อง', 15), 'PIN page did not open settings'
    shot('30-settings-menu'); tap('คนในครอบครัว')
    pick('family-setup.zip')
    one = saved()
    assert (one['num0'], one['num1'], one['pic1']) == (N1, N2, '') and pics() == [one['pic0']], f'{one} {pics()}'
    pick('broken-setup.zip')
    assert saved() == one and pics() == [one['pic0']], f'a bad file changed something: {saved()} {pics()}'
    sh(f'am start -n {PKG}/.HomeActivity')
    assert wait('โทรหา นำเข้าหนึ่ง') and not find('โทรหา นำเข้าสอง'), 'people not imported'
    shot('00-imported')
    sh(f'am start -n {PKG}/.CareActivity'); assert wait('รหัสผู้ดูแล')
    n = next(n for n in nodes() if n.get('class') == 'android.widget.EditText'); b = [int(v) for v in re.findall(r'\d+', n.get('bounds'))]
    sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep 1; input text 135790')
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent BACK')
    tap('ตกลง'); assert wait('ตั้งค่าเครื่อง', 15); tap('คนในครอบครัว')
    pick('nophoto-setup.zip')
    two = saved()
    assert two['num0'] == N4 and two['pic0'] == '' and pics() == [], f'old face kept: {two} {pics()}'


section = 1
check('caregiver PIN and one-file setup', import_setup)
section = 0
prefs()
print(sh(f'cmd role add-role-holder android.app.role.DIALER {PKG}; cmd role add-role-holder android.app.role.HOME {PKG}'))
time.sleep(2)
check('gets the phone app role', lambda: holds('DIALER'))
check('gets the home role', lambda: holds('HOME'))
check('home button opens our page', home)
shot('01-home-A')


section = 1


def all_visible():
    for t in ('โทรหา หนึ่ง', 'โทรหา สอง', 'โทรหา สาม', 'โทรหา สี่', '1669', 'ไฟฉาย'):
        b = find(t, True)
        assert b and b[3] <= 1600 and b[3] - b[1] >= 90, f'{t} {b}'
check('all buttons fit on one screen', all_visible)
check('back stays on home', lambda: (sh('input keyevent BACK'), time.sleep(1), find('โทรหา หนึ่ง'))[2])


def outgoing():
    home(); tap('โทรหา หนึ่ง')
    assert until(calls), 'Telecom has no call'
    assert wait('วางสาย', clickable=True), 'no hang up button'
    shot('02-calling')
    adb('emu', 'gsm', 'accept', N1)
    assert wait('กำลังคุย'), 'not shown as connected'
    shot('03-talking')
check('tap calls that person and shows the call page', outgoing)
check('speaker is on by itself', lambda: wait('เปิดอยู่', 4))


def speaker():
    tap('ลำโพง'); assert wait('ปิดอยู่', 5), 'did not turn off'
    tap('ลำโพง'); assert wait('เปิดอยู่', 5), 'did not turn on'
check('speaker button turns off and on', speaker)


def leave_and_return():
    sh('input keyevent HOME'); assert wait('กลับไปคุยสาย'), 'no way back'
    shot('04-home-during-call')
    assert find('1669', True), '1669 hidden during a call'
    tap('กลับไปคุยสาย'); assert wait('กำลังคุย')
check('1669 stays reachable during a call', leave_and_return)
def hang_up():
    tap('วางสาย'); assert until(lambda: not calls()), calls()
    assert wait('โทรหา หนึ่ง'), 'home page not shown again'
check('hang up ends the call and returns home', hang_up)
hang_all()


def no_sim():
    prefs(pretendNoSim=True); home(); tap('โทรหา หนึ่ง'); time.sleep(3)
    assert not calls() and find('โทรหา หนึ่ง') and not find('วางสาย'), 'shows a call that can not work'
    prefs(); home()
check('without a SIM no call page opens', no_sim)


def short_press():
    home(); tap('โทรหา สอง'); time.sleep(3); assert not calls(), calls()
check('short tap on a hold button does not call', short_press)


def long_press():
    home(); tap('โทรหา สอง', hold=1500)
    assert until(calls), 'Telecom has no call'
    assert len(calls()) == 1, calls()
check('press and hold calls once', long_press)
hang_all()


def double_tap():
    home(); b = wait('โทรหา สาม', clickable=True); x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    time.sleep(1); sh(f'input tap {x} {y}; input tap {x} {y}; input tap {x} {y}'); time.sleep(4)
    assert len(calls()) == 1, calls()
check('rapid taps make one call', double_tap)
hang_all()


def incoming():
    home(); sh('input keyevent SLEEP'); time.sleep(2)
    adb('emu', 'gsm', 'call', N3)
    assert wait('รับสาย', 15, True), 'no answer button'
    assert find('สาม'), 'caller not recognised'
    time.sleep(3); shot('05-incoming')
    tap('รับสาย')
    assert wait('กำลังคุย'), 'not connected'
    shot('06-answered')
    tap('วางสาย'); assert until(lambda: not calls()), calls()
check('incoming call with the screen off: photo page, answer, hang up', incoming)
hang_all()


def locked():
    home(); sh('locksettings set-disabled false; locksettings set-pin 2468')
    try:
        sh('input keyevent SLEEP'); time.sleep(3)
        adb('emu', 'gsm', 'call', N3)
        assert wait('รับสาย', 15, True), 'no answer button over the lock screen'
        assert 'mDreamingLockscreen=true' in sh('dumpsys window') or 'isKeyguardShowing=true' in sh('dumpsys activity activities') or 'mKeyguardShowing=true' in sh('dumpsys activity activities'), 'phone was not locked'
        shot('05b-incoming-locked'); tap('รับสาย'); assert wait('กำลังคุย'), 'not connected'
        tap('วางสาย'); assert until(lambda: not calls()), calls()
    finally:
        sh('locksettings clear --old 2468; locksettings set-disabled true; input keyevent WAKEUP; wm dismiss-keyguard')
check('incoming call while locked with a PIN', locked)
hang_all()


def left_page():
    home(); adb('emu', 'gsm', 'call', N3); assert wait('รับสาย', 15, True); time.sleep(3)
    sh('input keyevent HOME')
    pop = lambda: bool(re.search(r'NotificationRecord\(\S+ pkg=' + re.escape(PKG) + r' user=\S+ id=8 ', sh('dumpsys notification --noredact')))
    assert until(pop, 6), 'no pop-up after leaving a ringing call'
    shot('05c-left-ringing'); tap('กลับไปคุยสาย'); assert wait('รับสาย', 8, True)
    assert until(lambda: not pop(), 6), 'pop-up still covers the page'
    tap('ไม่รับ'); assert until(lambda: not calls()), calls()
check('leaving a ringing call shows a pop-up, returning removes it', left_page)
hang_all()


def trace(): return re.findall(r'SeniorRing: (\w+)', adb('logcat', '-d', '-s', 'SeniorRing'))


def playing():
    """Ringtone players that Android itself reports as started."""
    return [l.strip()[:220] for l in sh('dumpsys audio').splitlines() if 'NOTIFICATION_RINGTONE' in l and 'state:started' in l]


def ring_turns():
    prefs(pretendVoice=1); home(); time.sleep(4); adb('logcat', '-c', '-b', 'main'); adb('emu', 'gsm', 'call', N3); assert wait('รับสาย', 15, True)
    assert until(playing, 5), 'Android reports no ringtone playing'
    overlap = 0; end = time.time() + 25
    while time.time() < end and trace().count('ring') < 3:
        t1 = trace(); p = playing(); t2 = trace()
        if t1 == t2 and t1[-1:] == ['say'] and p: overlap += 1
        time.sleep(.3)
    t = [x for x in trace() if x != 'spare']; print('RING', trace(), 'OVERLAP', overlap); assert t[:5] == ['ring', 'say', 'ring', 'say', 'ring'], t
    assert overlap <= 1, f'the ringtone plays while the name is spoken ({overlap})'
    assert until(playing, 3), 'the ringtone did not come back'
    tap('รับสาย'); assert wait('กำลังคุย'); assert until(lambda: trace()[-1:] == ['stop'], 5), trace()
    time.sleep(8); assert trace()[-1] == 'stop' and not playing(), f'still ringing during the call: {trace()} {playing()}'
    tap('วางสาย'); assert until(lambda: not calls()), calls()


def ring_voice_fails():
    prefs(pretendVoice=2); home(); time.sleep(4); adb('logcat', '-c', '-b', 'main'); adb('emu', 'gsm', 'call', N3); assert wait('รับสาย', 15, True)
    assert until(lambda: 'say' in trace(), 10), trace(); assert until(lambda: trace()[-1] == 'ring', 5), trace()
    time.sleep(12); assert playing() and trace().count('say') == 1, f'not ringing on after the voice failed: {trace()}'
    tap('ไม่รับ'); assert until(lambda: not calls()), calls()


def ring_quiet():
    home(); time.sleep(3); adb('logcat', '-c', '-b', 'main'); adb('emu', 'gsm', 'call', N3); assert wait('รับสาย', 15, True); assert until(playing, 5)
    sh('input keyevent VOLUME_DOWN'); assert until(lambda: trace()[-1:] == ['stop'], 5), trace()
    time.sleep(7); assert trace()[-1] == 'stop' and not playing(), f'{trace()} {playing()}'
    tap('ไม่รับ'); assert until(lambda: not calls()), calls(); time.sleep(3)
    adb('logcat', '-c', '-b', 'main'); adb('emu', 'gsm', 'call', N3); assert wait('รับสาย', 15, True); assert until(playing, 6), 'the next call stays silent'
    tap('ไม่รับ'); assert until(lambda: not calls()), calls(); assert until(lambda: not playing(), 5), 'rings on after refusing'
check('a failing voice leaves the phone ringing', ring_voice_fails)
hang_all(); prefs()
check('volume key quiets one call, the next one rings', ring_quiet)
hang_all()
check('ringtone and spoken name take turns and stop when answered', ring_turns)
hang_all()


def stranger():
    home(); adb('emu', 'gsm', 'call', STRANGER)
    assert wait('ไม่รู้จัก', 15); shot('07-stranger')
    tap('ไม่รับ'); assert until(lambda: not calls()), calls()
check('unknown caller is not shown as family, can be refused', stranger)
hang_all()


def waiting():
    home(); tap('โทรหา หนึ่ง'); assert until(lambda: calls()); adb('emu', 'gsm', 'accept', N1); assert wait('กำลังคุย'); adb('logcat', '-c', '-b', 'main')
    adb('emu', 'gsm', 'call', N4); assert wait('รับสาย', 15, True) and find('สี่'); shot('08-second-call')
    assert until(lambda: 'beep' in trace(), 5), trace(); time.sleep(2); assert not playing(), 'rings loudly while talking'; tap('ไม่รับ'); assert until(lambda: trace()[-1:] == ['stop'], 5), trace(); assert wait('กำลังคุย') and find('หนึ่ง'), 'first call not shown again'
    assert len(calls()) == 1, calls()
check('second call can be refused without losing the first', waiting)
hang_all()


def sos():
    home(); tap('1669'); time.sleep(2); assert not find('โทร 1669', True), 'a short tap opened the 1669 page'
    tap('1669', 1500); assert wait('โทร 1669', clickable=True); shot('09-1669-confirm')
    tap('โทร 1669'); time.sleep(1.5); assert not find('ไม่ได้โทร 1669 จริง'), 'a short tap was enough to call'
    tap('โทร 1669', 1500); assert wait('ไม่ได้โทร 1669 จริง'); shot('10-1669-test-mode')
    time.sleep(2); assert not calls(), calls()
check('1669 needs two steps and never calls in test mode', sos)


def layout_b():
    prefs(light=True); home(); shot('11-home-B'); all_visible()
check('layout B fits on one screen', layout_b)


def two_steps(light):
    prefs(more=(1, 2), light=light); home(); n = 'B' if light else 'A'; shot('14-first-page-' + n)
    for t in ('โทรหา หนึ่ง', 'โทรหา สี่', 'ดูคนอื่น', '1669', 'ไฟฉาย'): b = find(t, True); assert b and b[3] <= 1600, t
    assert not find('โทรหา สอง') and not find('โทรหา สาม'), 'others are on the first page'
    sos1 = find('1669', True)
    b = find('ดูคนอื่น', True); x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    sh(f'input tap {x} {y}; input tap {x} {y}'); time.sleep(2)
    assert not calls(), 'a double tap called somebody'
    assert find('โทรหา สอง กดค้าง', True) and find('โทรหา สาม', True) and not find('โทรหา หนึ่ง'); shot('15-others-' + n)
    assert find('1669', True) == sos1, f'1669 moved {sos1} {find("1669", True)}'
    tap('โทรหา สอง'); time.sleep(3); assert not calls(), 'short tap called'
    tap('กลับ'); assert wait('โทรหา หนึ่ง', 5)
    tap('ดูคนอื่น'); assert wait('โทรหา สาม', 5); sh('input keyevent BACK'); assert wait('โทรหา หนึ่ง', 5)
    if light: return
    tap('ดูคนอื่น'); assert wait('โทรหา สาม', 5); assert until(lambda: find('โทรหา หนึ่ง'), 75), 'did not return by itself'
    tap('ดูคนอื่น'); tap('โทรหา สอง', hold=1500); assert until(calls), 'hold did not call'
    assert wait('วางสาย', clickable=True); sh('input keyevent HOME'); assert wait('กลับไปคุยสาย')
    tap('ดูคนอื่น'); assert wait('กลับ', 5, True) and not find('กลับไปคุยสาย'), 'no way back to the first page during a call'
    tap('กลับ'); tap('กลับไปคุยสาย')
    tap('วางสาย'); assert until(lambda: not calls()), calls(); assert wait('โทรหา หนึ่ง'), 'not on the first page after a call'
    tap('โทรหา สี่'); assert until(calls), 'first page did not call'; tap('วางสาย'); assert until(lambda: not calls()), calls()
check('others sit one step in, layout A', lambda: two_steps(False))
hang_all()
check('others sit one step in, layout B', lambda: two_steps(True))
hang_all()


def circle():
    """A round test picture: any cropping shows at once."""
    import struct, zlib
    n = 240; rows = b''
    for y in range(n):
        rows += b'\0' + b''.join(b'\x20\x90\x40' if (x - 120) ** 2 + (y - 120) ** 2 < 116 ** 2 else b'\xf0\xe0\xb0' for x in range(n))
    c = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d))
    with open('/tmp/circle.jpg', 'wb') as f:
        f.write(b'\x89PNG\r\n\x1a\n' + c(b'IHDR', struct.pack('>IIBBBBB', n, n, 8, 2, 0, 0, 0)) + c(b'IDAT', zlib.compress(rows)) + c(b'IEND', b''))
    adb('push', '/tmp/circle.jpg', '/data/local/tmp/circle.jpg'); d = f'/data/data/{PKG}/files'
    for i in range(4): sh(f'mkdir -p {d}; cp /data/local/tmp/circle.jpg {d}/photo{i}.jpg')
    sh(f'chown -R $(stat -c %u:%g /data/data/{PKG}) {d}; restorecon -R /data/data/{PKG}')


def family():
    circle(); prefs(more=(1, 2, 3), hold=(1, 2, 3), light=True); home(); shot('20-photo-B'); tap('ดูคนอื่น'); time.sleep(1); shot('21-photo-others-B')
    prefs(more=(1, 2, 3), hold=(1, 2, 3)); home(); shot('16-family-first')
    assert not any(find('โทรหา ' + n) for n in ('สอง', 'สาม', 'สี่'))
    tap('ไฟฉาย'); time.sleep(2); assert find('ไฟฉาย ปิดอยู่'), 'a short tap switched the torch'
    tap('ไฟฉาย', hold=1500); assert wait('ไฟฉาย เปิดอยู่', 5), 'holding did not switch the torch on'; shot('17-torch-on')
    tap('ไฟฉาย'); time.sleep(2); assert find('ไฟฉาย เปิดอยู่'), 'a short tap switched the torch off'
    tap('ไฟฉาย', hold=1500); assert wait('ไฟฉาย ปิดอยู่', 5), 'holding did not switch the torch off'
    for n in ('สอง', 'สาม', 'สี่'):
        tap('ดูคนอื่น'); assert find(f'โทรหา {n} กดค้าง', True); shot('18-family-others')
        tap('โทรหา ' + n); time.sleep(2); assert not calls(), n + ' was called by a short tap'
        tap('โทรหา ' + n, hold=1500); assert until(calls), n; assert wait(n) and wait('วางสาย', clickable=True)
        tap('วางสาย'); assert until(lambda: not calls()), calls(); assert wait('โทรหา หนึ่ง')
check('one person in front, three behind, everything but him needs a hold', family)
hang_all()


section = 2


def diary(): return sh(f'cat /data/data/{PKG}/files/diary.txt')[-2500:]


def battery():
    prefs(more=(1, 2, 3), hold=(1, 2, 3), speakBattery=True); home()
    try:
        for level, plug in ((35, 0), (15, 0), (5, 0), (35, 1), (100, 1)):
            sh(f'dumpsys battery set level {level}; dumpsys battery set ac {plug}; dumpsys battery set usb 0; dumpsys battery set status {2 if plug else 3}')
            want = ('กำลังชาร์จ ' if plug else 'แบต ') + f'{level}%'
            assert wait(want, 8), want
            time.sleep(1); shot(f'19-battery-{level}-{"plugged" if plug else "alone"}')
        for _ in range(6): sh('dumpsys battery set ac 0; dumpsys battery set ac 1')
        time.sleep(4); assert wait('กำลังชาร์จ 100%', 5)
    finally: sh('dumpsys battery reset')
check('battery bar follows level and plug', battery)


def battery_voice():
    """Low: said again and again until it is plugged in (a minute lasts a second here), the family is told once for each level."""
    said = lambda n: len(re.findall(rf'battery said {n}\b', diary().split('app start')[-1]))
    def ask(): sh(f'am broadcast -n {PKG}/.BootReceiver -a battery'); time.sleep(1)
    sh('dumpsys battery set level 60; dumpsys battery set ac 0; dumpsys battery set usb 0; dumpsys battery set wireless 0; dumpsys battery set status 3')
    try:
        prefs(speakBattery=True, pretendVoice=1, pretendDay=True, pretendFast=True); home(); ask(); assert said(20) == 0
        sh('dumpsys battery set level 15'); assert until(lambda: said(20) == 1, 8), diary(); assert 'notice' in diary().split('app start')[-1], diary(); time.sleep(5); ask(); assert said(20) == 1, 'too often'
        sh('dumpsys battery set level 4'); assert until(lambda: said(5) == 1, 8), diary(); time.sleep(17); ask(); assert until(lambda: said(5) == 2, 4), diary()
        assert diary().split('app start')[-1].count('battery low') == 2, diary()
        sh('dumpsys battery set ac 1'); time.sleep(18); ask(); assert said(5) == 2, 'speaks on while charging'
    finally: sh('dumpsys battery reset')
check('low battery is said again until plugged in', battery_voice)
if PART == 2: import sys; sys.exit(0)


def awake(): return 'mWakefulness=Awake' in sh('dumpsys power')


def lit_on_charger():
    def plug(on): sh(f'dumpsys battery set ac {int(on)}; dumpsys battery set usb 0; dumpsys battery set wireless 0; dumpsys battery set status {2 if on else 3}')
    def sbrt():
        m = re.search(r'sbrt=([\d.]+)', sh(f'dumpsys window windows | grep -A14 "Window{{.*HomeActivity"')); return float(m[1]) if m else None
    sh('svc power stayon false; settings put system screen_off_timeout 8000')
    try:
        plug(True); prefs(stayOn=True); home(); time.sleep(20); assert awake(), 'the screen went off on the charger'
        plug(False); assert until(lambda: not awake(), 25), 'the screen stays on without the charger'
        plug(True); prefs(stayOn=False); home(); assert until(lambda: not awake(), 25), 'the switch has no effect'
        prefs(stayOn=True, pretendNight=True); home(); assert sbrt() is None, sbrt()
        assert until(lambda: (sbrt() or 1) < 0.1, 40), f'not dimmed at night: {sbrt()}'; assert awake()
        tap('โทรหา หนึ่ง'); time.sleep(3); assert not calls(), 'the first tap on a dimmed page called'; assert sbrt() is None, 'still dim'
        tap('โทรหา หนึ่ง'); assert until(calls), 'the second tap did not call'; tap('วางสาย'); assert until(lambda: not calls()), calls()
        prefs(more=(1, 2, 3), stayOn=True, pretendNight=True); home(); tap('ดูคนอื่น'); assert wait('โทรหา สาม', 5); t0 = time.time()
        while time.time() - t0 < 50: time.sleep(1)
        assert sbrt(), 'second page not dimmed'; tap('โทรหา สาม'); time.sleep(20); assert not calls(), 'a waking tap called'
        assert find('โทรหา สาม') and not find('โทรหา หนึ่ง'), 'the page turned under the finger after a waking tap'
        assert until(lambda: find('โทรหา หนึ่ง'), 60), 'never went back to the first page'
    finally: sh('settings put system screen_off_timeout 600000; dumpsys battery reset; input keyevent WAKEUP')
check('stays lit on the charger, dims at night, first tap only lights', lit_on_charger)
hang_all()


def reminder():
    t = datetime.strptime(sh('date +%H:%M'), '%H:%M') + timedelta(minutes=2)
    prefs(medOn0=True, medAt0=t.hour * 60 + t.minute); home(); sh('input keyevent SLEEP')
    assert wait('กินแล้ว', 150, True), 'did not appear'
    shot('12-reminder'); tap('กินแล้ว'); time.sleep(2)
    assert 'ReminderService' not in sh(f'dumpsys activity services {PKG}'), 'still playing'
check('medicine reminder wakes the screen and stops when pressed', reminder)


def alarms():
    """Minutes from now of each alarm this app has set."""
    now = int(sh('date +%s')) * 1000
    return sorted({round((int(w) - now) / 60000, 1) for w in re.findall(r'Alarm\{\w+ [^}]*?origWhen (\d+)[^}]*' + re.escape(PKG) + r'\}', sh('dumpsys alarm'))})


def reminder_call():
    t = datetime.strptime(sh('date +%H:%M'), '%H:%M') + timedelta(minutes=2)
    prefs(medOn0=True, medAt0=t.hour * 60 + t.minute); home()
    assert wait('กินแล้ว', 150, True); adb('emu', 'gsm', 'call', N1)
    assert wait('รับสาย', 15, True), 'call hidden by the reminder'
    assert until(lambda: any(3.5 < m < 5.5 for m in alarms()), 6), f'alarms: {alarms()}'
    tap('ไม่รับ'); assert wait('โทรหา หนึ่ง', 15), 'home not shown after the call'
    assert wait('กินแล้ว', 400, True), 'the reminder never came back'
    tap('กินแล้ว')
check('a call interrupts the reminder, which comes back five minutes later', reminder_call)
hang_all()


def pref(k):
    m = re.search(rf'name="{k}"(?: value="([^"]*)"|>([^<]*)<)', sh(f'cat /data/data/{PKG}/shared_prefs/senior.xml')); return (m[1] or m[2]) if m else None


def pictures():
    m = (int(sh('date +%H')) * 60 + 1380) % 1440  # an hour ago or more: no alarm rings during this test
    prefs(more=(1, 2, 3), hold=(1, 2, 3), **{f'medOn{i}': True for i in range(8)}, **{f'medAt{i}': m for i in range(8)}); circle(); home()
    for i in range(8):
        sh(f'am start-foreground-service -n {PKG}/.ReminderService --ei i {i}')
        t = 'หยอดแล้ว' if i == 7 else 'กินแล้ว'
        assert wait(t, 10, True), i; b = find(t, True); q = find('ไม่แน่ใจ โทรหา หนึ่ง', True); assert q and q[3] <= 1600, q
        shot(f'40-medicine-{i}'); time.sleep(1); tap(t); assert wait('โทรหา หนึ่ง', 8), 'page did not close'
    log = pref('medLog'); sh(f'am start-foreground-service -n {PKG}/.ReminderService --ei i 1 --ez test true')
    assert wait('จบการทดสอบ', 10, True); shot('41-medicine-trial'); time.sleep(1); tap('จบการทดสอบ'); time.sleep(2)
    assert log.count('|1') >= 8 and pref('medLog') == log, 'a trial run was noted as a dose'
check('eight medicine pictures, a trial leaves no trace', pictures)


def medicine():
    t = datetime.fromisoformat(sh("date '+%Y-%m-%dT%H:%M:00'")) + timedelta(minutes=2)
    prefs(medOn1=True, medAt1=t.hour * 60 + t.minute, pretendVoice=1, medDelay=15000); home(); adb('logcat', '-c', '-b', 'main')
    assert wait('กินแล้ว', 160, True), 'did not appear'
    assert until(lambda: 'again' in trace(), 240), f'no repeat {trace()}'
    assert 'first' not in trace()[trace().index('again'):], trace()
    assert find('ถามว่าทำแล้วหรือยัง'), 'the words ask, but the picture still orders'; shot('42-medicine-asking')
    tap('ไม่แน่ใจ โทรหา หนึ่ง'); assert until(calls), 'help button did not call'; tap('วางสาย'); assert until(lambda: not calls()), calls()
    assert wait('กินแล้ว', 60, True), 'not asked again after the help call'
    time.sleep(1); tap('กินแล้ว'); time.sleep(2)
    assert pref('medState1') == '1' and '|1|' in pref('medLog'), f'{pref("medState1")} {pref("medLog")}'
    sh(f'am start-foreground-service -n {PKG}/.ReminderService --ei i 1'); time.sleep(6)
    assert not find('กินแล้ว'), 'asked again for a dose that was confirmed today'
check('unanswered medicine repeats safely, a confirmed dose never returns', medicine)


def medicine_moved():
    """The words "take it" were used, then the time of day was moved to later today: it may only ask."""
    t = datetime.fromisoformat(sh("date '+%Y-%m-%dT%H:%M:00'")) + timedelta(minutes=2)
    prefs(medOn1=True, medAt1=t.hour * 60 + t.minute, pretendVoice=1); home(); adb('logcat', '-c', '-b', 'main')
    assert until(lambda: 'first' in trace(), 160), 'did not start'
    sh(f'am force-stop {PKG}'); f = f'/data/data/{PKG}/shared_prefs/senior.xml'
    t = datetime.fromisoformat(sh("date '+%Y-%m-%dT%H:%M:00'")) + timedelta(minutes=2); m = t.hour * 60 + t.minute
    sh(f"sed -i -E 's/(name=.medAt1. value=.)[0-9]+/\\1{m}/; s/(name=.medDay1. value=.)[0-9]+/\\10/; s/(name=.medState1. value=.)[0-9]+/\\13/; s/(name=.medTry1. value=.)[0-9]+/\\10/' {f}")
    assert pref('medAt1') == str(m) and pref('medDay1') == '0' and pref('medTry1') == '0', sh(f'cat {f}')
    adb('logcat', '-c', '-b', 'main'); home()
    assert wait('กินแล้ว', 160, True), 'the moved time did not ring'
    time.sleep(3); assert trace() and 'first' not in trace(), trace(); assert find('ถามว่าทำแล้วหรือยัง'), 'shows an order'; tap('กินแล้ว')
check('a moved medicine time never says take it twice', medicine_moved)
hang_all()


def medicine_crash():
    """Android ends the app while it speaks: the dose comes back, and the words "take it" are not said again."""
    t = datetime.fromisoformat(sh("date '+%Y-%m-%dT%H:%M:00'")) + timedelta(minutes=2)
    prefs(medOn1=True, medAt1=t.hour * 60 + t.minute, pretendVoice=1, medDelay=15000); home(); adb('logcat', '-c', '-b', 'main')
    assert until(lambda: 'first' in trace(), 160), 'did not start'
    sh(f'kill -9 $(pidof {PKG})'); time.sleep(3); sh('input keyevent HOME')
    assert until(lambda: 'again' in trace(), 90), f'never came back {trace()}'
    assert until(lambda: pref('medState1') == '2', 240), f'no end after three times: {pref("medState1")} {pref("medTry1")}'
    assert trace().count('first') == 1 and 'again' in trace(), trace()
    n = len(trace()); time.sleep(40); assert len(trace()) == n, 'still asking after three times'
    assert '|2' in pref('medLog'), pref('medLog')
    assert wait('กินแล้ว', 5, True), 'the page must stay for a late answer'; tap('กินแล้ว'); time.sleep(2)
    assert pref('medState1') == '1', 'a late answer was not stored'
check('medicine survives a crash, asks three times, takes a late answer', medicine_crash)
hang_all()


def settings():
    prefs(); home(); sh(f'am start -n {PKG}/.CareActivity'); assert wait('ตั้งรหัสผู้ดูแล')
    for n in [n for n in nodes() if n.get('class') == 'android.widget.EditText']:
        b = [int(v) for v in re.findall(r'\d+', n.get('bounds'))]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep 1; input text 135790')
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent BACK')
    tap('ตกลง'); assert wait('ตั้งค่าเครื่อง', 15); shot('31-settings-menu')
    names = ('ความพร้อมของเครื่อง', 'คนในครอบครัว', 'เตือนกินยา', 'หน้าจอและการกด', 'การโทรและเสียง', 'ฉุกเฉินและรหัส')
    for t in names: b = find(t, True); assert b and b[3] <= 1600, f'{t} needs scrolling {b}'
    for i, t in enumerate(names):
        tap(t); assert wait('‹  กลับ', 6), t; shot(f'32-settings-{i + 1}'); sh('input keyevent BACK'); assert wait('ตั้งค่าเครื่อง', 6), 'back did not return to the menu'
    tap('เตือนกินยา'); tap('หลังอาหารเช้า'); tap('เปิดเตือนช่วงนี้'); time.sleep(1); shot('33-settings-medicine')
    assert pref('medOn1') == 'true', pref('medOn1')
    adb('logcat', '-c', '-b', 'main'); tap('ลองเตือนตอนนี้'); assert wait('จบการทดสอบ', 10, True); time.sleep(1)
    assert not find('กินแล้ว'), 'a trial looks like a real reminder'
    tap('จบการทดสอบ'); assert wait('ลองเตือนตอนนี้', 10), 'did not come back to settings'
    sh('input keyevent BACK'); assert wait('หลังอาหารเช้า', 6); shot('34-settings-medicines'); sh('input keyevent BACK'); assert wait('ตั้งค่าเครื่อง', 6)
check('six settings groups, back goes one step', settings)


def report():
    """Goes on from the settings page. The report must help without giving away who is in the family."""
    if not find('รายงานปัญหา', True): sh('input swipe 360 1300 360 500 400')
    tap('รายงานปัญหา'); tap('สายเข้าไม่ขึ้น'); shot('35-report')
    for _ in range(6):
        if find('สร้างรายงาน', True): break
        sh('input swipe 360 1200 360 700 400')
    b = next([int(v) for v in re.findall(r'\d+', n.get('bounds'))] for n in nodes() if n.get('class') == 'android.widget.EditText')
    sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep 1; input text call%s{STRANGER}%snow')
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent BACK')
    for _ in range(6):
        if find('สร้างรายงาน', True): break
        sh('input swipe 360 1200 360 700 400')
    tap('สร้างรายงาน'); tap('คัดลอกรายงาน'); time.sleep(4); shot('36-report-text')
    t = max((n.get('text', '') for n in nodes()), key=len)
    for k in ('[อาการ]', '- สายเข้าไม่ขึ้น', 'call [เลข] now', '[เครื่อง]', 'person 1: on true', '[บันทึกเหตุการณ์ล่าสุด]', 'app start', 'med 1'): assert k in t, f'missing {k}: {t[:3000]}'
    for k in (N1, N2, N3, N4, STRANGER, 'หนึ่ง', 'สอง', 'สาม', 'สี่', '135790', 'อ่านไม่ได้'): assert k not in t, f'gives away {k}'
    with open(f'{OUT}/report.txt', 'w') as f: f.write(t)
check('the problem report helps and gives nobody away', report)


section = 3
FAM = 'com.tas.seniorfamily'


def code():
    """The same as Pair.code() makes."""
    import hashlib, secrets
    abc = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; k = secrets.token_bytes(16); k += hashlib.sha256(k).digest()[:3]
    bits = ''.join(f'{b:08b}' for b in k).ljust(155, '0'); t = ''.join(abc[int(bits[i:i + 5], 2)] for i in range(0, 155, 5))
    return 'SP1-' + '-'.join(t[i:i + 4] for i in range(0, 31, 4))


def net_log(): return re.findall(r'SeniorNet: (\w+)', adb('logcat', '-d', '-s', 'SeniorNet'))
def by_sim(): return any('TelephonyConnectionService' in c for c in calls())
def net_clear(): adb('logcat', '-c', '-b', 'main')
SERVER = 'http://10.0.2.2:8099'
LINK = code(); LINK2 = code()


def net_setup():
    import sys; sys.path.insert(0, 'test'); import fake_ntfy; fake_ntfy.start()
    print(adb('install', '-r', '-g', 'family/build/outputs/apk/debug/family-debug.apk', ok=False))
    sh(f'dumpsys deviceidle whitelist +{PKG}; dumpsys deviceidle whitelist +{FAM}')
    circle(); prefs(more=(1, 2, 3), hold=(1, 2, 3), link0=LINK, link1=LINK2, server=SERVER, alias0='ชื่อเล่น')
    with open('/tmp/family.xml', 'w') as f: f.write(f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="server">{SERVER}</string><string name="number">{N1}</string><boolean name="samePhone" value="true"/></map>\n')
    d = f'/data/data/{FAM}/shared_prefs'; adb('push', '/tmp/family.xml', '/data/local/tmp/family.xml')
    sh(f'mkdir -p {d}; cp /data/local/tmp/family.xml {d}/family.xml; chown -R $(stat -c %u:%g /data/data/{FAM}) {d}; chmod 660 {d}/family.xml; restorecon -R /data/data/{FAM}')
    sh(f'mkdir -p /data/data/{FAM}/files; cp /data/local/tmp/circle.jpg /data/data/{FAM}/files/face.jpg; chown -R $(stat -c %u:%g /data/data/{FAM}) /data/data/{FAM}/files; restorecon -R /data/data/{FAM}')
    home(); assert until(lambda: 'net online' in diary(), 20), diary()
    sh(f'am start -n {FAM}/.MainActivity'); assert wait('วางรหัสที่คัดลอกไว้'); shot('50-family-link')
    b = next([int(v) for v in re.findall(r'\d+', n.get('bounds'))] for n in nodes() if n.get('class') == 'android.widget.EditText')
    sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep 1; input text {LINK[:-1] + ("A" if LINK[-1] != "A" else "J")}')
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent BACK')
    tap('เชื่อมด้วยรหัสที่พิมพ์'); time.sleep(2); assert find('วางรหัสที่คัดลอกไว้'), 'a wrong code was taken'
    sh(f'input tap {b[2] - 30} {(b[1] + b[3]) // 2}; input keyevent MOVE_END DEL; input text {LINK[-1]}')
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent BACK')
    tap('เชื่อมด้วยรหัสที่พิมพ์'); assert wait('ให้สายเข้าดังได้แน่นอน'); shot('51-family-settings')
    sh('input keyevent BACK'); assert wait('ติดต่อได้ล่าสุด', 45), 'the elder phone did not answer'; time.sleep(1); shot('52-family-home')
    n = [r for r in sh('dumpsys notification --noredact').split('mArchive')[0].split('NotificationRecord(')[1:] if f'pkg={FAM}' in r[:200]]
    assert any('คุณพ่อ แบต ' in r and 'vis=SECRET' in r for r in n), (len(n), [r[:900] for r in n]); sh('cmd statusbar expand-notifications'); time.sleep(3); shot('52b-family-line'); sh('cmd statusbar collapse'); time.sleep(1)
check('family app takes the code and sees the other phone', net_setup)


def elder_calls():
    net_clear(); home(); tap('โทรหา หนึ่ง')
    assert until(lambda: 'RINGING_HERE' in net_log(), 20), f'{net_log()} {diary()}'
    time.sleep(2); shot('53-elder-calls-by-net'); assert not by_sim(), 'the SIM was used'
    n = sh('dumpsys notification --noredact'); n = n[n.find(f'pkg={FAM}'):][:6000]
    assert 'CallStyle' in n and re.search(r'android.largeIcon=Icon|android.callPerson=Person', n), n[:3000]
    sh('cmd statusbar expand-notifications'); time.sleep(3); shot('53b-family-notification'); sh('cmd statusbar collapse'); time.sleep(1)
    sh(f'am start -n {FAM}/.CallActivity'); assert wait('รับสาย', 10, True); shot('54-family-incoming'); tap('รับสาย')
    assert until(lambda: 'TALKING' in net_log(), 25), f'{net_log()} {diary()}'
    assert wait('คุยผ่านเน็ต', 8); shot('55-family-talking')
    assert until(lambda: 'net TALKING' in diary(), 10), diary()
    sh(f'am start -n {PKG}/.InCallActivity'); assert wait('กำลังคุย', 10), diary(); shot('56-elder-talking')
    assert find('ลำโพง เปิดอยู่'), 'speaker is not on by itself'
    tap('วางสาย'); assert until(lambda: 'END_DONE' in net_log(), 10), net_log(); assert until(lambda: not calls(), 10), calls()
    time.sleep(8); assert not calls(), 'a SIM call followed a good call'
check('elder calls over the internet, talks, hangs up', elder_calls)
hang_all()


def family_calls():
    net_clear(); sh('input keyevent HOME'); sh(f'am start -n {FAM}/.MainActivity'); tap('โทรหาคุณพ่อ')
    assert wait('ไม่รับ', 20, True), f'elder phone does not ring {net_log()} {diary()}'; time.sleep(1); shot('57-elder-incoming-by-net')
    assert find('หนึ่ง'), 'the caller is not shown'
    tap('รับสาย'); assert until(lambda: 'TALKING' in net_log(), 25), f'{net_log()} {diary()}'
    assert wait('กำลังคุย', 10); sh(f'am start -n {FAM}/.CallActivity'); assert wait('คุยผ่านเน็ต', 8)
    tap('วางสาย'); assert until(lambda: not calls(), 10), calls(); time.sleep(4); assert not find('วางสาย'), 'the page stays after hanging up'
    # a page that another page of the app opened must follow the call to its end
    top = lambda: sh('dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity"')
    net_clear(); sh(f'input keyevent HOME; am start -n {FAM}/.MainActivity'); tap('โทรหาคุณพ่อ'); assert until(lambda: 'RINGING_THERE' in net_log(), 20), net_log()
    assert wait('รับสาย', 15, True); sh(f'am start -n {FAM}/.MainActivity --activity-reorder-to-front'); tap('กลับไปที่สาย'); assert wait('เครื่องปลายทางกำลังดัง', 8), top()
    assert until(lambda: 'END_NO_ANSWER' in net_log(), 45), net_log(); time.sleep(4)
    raw = adb('logcat', '-d', '-s', 'SeniorNet'); assert 'NOPAGE' not in raw, 'the call page did not hear the end'
    assert '.CallActivity' not in top(), top(); shot('57b-family-after-call')
check('family calls over the internet, elder answers', family_calls)
hang_all()


def box(c, elder):
    import hashlib, hmac
    abc = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; bits = ''.join(f'{abc.index(x):05b}' for x in c[4:].replace('-', ''))
    return 'sp1_' + hmac.new(bytes(int(bits[i:i + 8], 2) for i in range(0, 128, 8)), b'box elder' if elder else b'box family', hashlib.sha256).hexdigest()[:40]


def second():
    """One more person on the family phone: by SIM with only a number, over the internet with a code, and the maker of a code reads the other box."""
    import fake_ntfy; f = f'/data/data/{FAM}/shared_prefs/family.xml'
    def put(*rows):
        sh(f'input keyevent HOME; am force-stop {FAM}'); time.sleep(1)
        sh(f"sed -i -E 's#<string name=.(name2|number2|link2).>[^<]*</string>##g; s#<boolean name=.host2.[^>]*>##; s#</map>#{''.join(rows)}</map>#' {f}"); sh(f'am start -n {FAM}/.MainActivity'); assert wait('โทรหาคุณพ่อ')
    who = f'<string name="name2">มะลิ</string><string name="number2">{N2}</string>'
    put(who); net_clear(); shot('57c-family-two'); tap('โทรหามะลิ'); assert until(by_sim, 8), f'{net_log()} {calls()}'; assert f'SIM {N2}' in adb('logcat', '-d', '-s', 'SeniorNet'), 'the SIM called somebody else'; hang_all()
    put(who, f'<string name="link2">{LINK2}</string>'); time.sleep(5); net_clear(); tap('โทรหามะลิ')
    assert wait('ไม่รับ', 20, True), f'{net_log()} {diary()}'; assert find('สอง'), 'the wrong caller is shown'
    tap('รับสาย'); assert until(lambda: 'TALKING' in net_log(), 25), f'{net_log()} {diary()}'
    sh(f'am start -n {FAM}/.CallActivity'); assert wait('คุยผ่านเน็ต', 8) and find('มะลิ'), 'the wrong name'; shot('57d-family-second-talking'); tap('วางสาย'); assert until(lambda: not calls(), 10), calls()
    mine = code(); put(who, f'<string name="link2">{mine}</string><boolean name="host2" value="true" />')
    assert until(lambda: box(mine, True) in fake_ntfy.read, 15), 'the maker of the code does not read its box'; assert box(mine, False) not in fake_ntfy.read and box(LINK, False) in fake_ntfy.read
    sh(f'am start -n {FAM}/.MainActivity'); tap('ตั้งค่า')
    for _ in range(6):
        if find('วางรหัสจากคนที่สอง') or find('ลบคนที่สอง'): break
        sh('input swipe 300 1100 300 300 300'); time.sleep(1)
    shot('57e-family-second-settings'); assert find('ส่งรหัสให้คนที่สองอีกครั้ง'); put('')
check('a second person on the family phone', second)
hang_all()


def refused():
    net_clear(); home(); tap('โทรหา หนึ่ง'); assert until(lambda: 'RINGING_HERE' in net_log(), 20), net_log()
    sh(f'am start -n {FAM}/.CallActivity'); tap('ไม่รับ'); assert until(lambda: 'END_REFUSED' in net_log(), 10), net_log()
    time.sleep(9); assert not calls(), 'a refused call was tried again by SIM'
check('a refused internet call is not repeated by SIM', refused)
hang_all()


def only_known():
    """A number nobody knows is silent here and told to the main phone; a hospital from the list rings by its name."""
    def told(): return any(f'เบอร์ไม่รู้จัก {STRANGER}' in r for r in sh('dumpsys notification --noredact').split('mArchive')[0].split('NotificationRecord('))
    home(); adb('logcat', '-c', '-b', 'main'); adb('emu', 'gsm', 'call', STRANGER)
    assert until(told, 20), diary(); assert not calls() and not find('รับสาย') and find('โทรหา หนึ่ง') and 'ring' not in trace(), trace(); shot('57f-elder-stays-quiet')
    adb('emu', 'gsm', 'call', N1); assert wait('รับสาย', 15, True), 'a known number does not ring any more'; tap('ไม่รับ'); assert until(lambda: not calls()), calls()
    same = dict(more=(1, 2, 3), hold=(1, 2, 3), link0=LINK, link1=LINK2, server=SERVER, alias0='ชื่อเล่น')
    prefs(okNumbers=f'โรงพยาบาล {STRANGER[:3]}-{STRANGER[3:]}', **same); home(); adb('emu', 'gsm', 'call', STRANGER)
    assert wait('รับสาย', 15, True), 'the hospital does not ring'; assert find('โรงพยาบาล'); shot('57g-elder-hospital'); tap('ไม่รับ'); assert until(lambda: not calls()), calls()
    prefs(**same); home(); assert until(lambda: 'net online' in diary().split('app start')[-1], 25), diary()
check('only known numbers ring, others are told to the main phone', only_known)
hang_all()


def sim_takes_over():
    sh(f'am force-stop {FAM}'); home(); tap('โทรหา หนึ่ง')
    assert until(lambda: 'net ended OFFLINE' in diary().split('net dial asked')[-1], 30), diary()
    assert until(by_sim, 12), f'no SIM call {calls()} {diary()}'
    shot('58-sim-took-over'); assert wait('วางสาย', 8, True); tap('วางสาย'); assert until(lambda: not calls()), calls()
check('nobody there: the SIM call follows by itself', sim_takes_over)
hang_all()


def troubles():
    """What goes wrong on the elder's phone pops up on the main phone, and also when it falls silent."""
    sh(f'am start -n {FAM}/.MainActivity'); assert wait('ติดต่อได้ล่าสุด', 45)
    assert until(lambda: 'คุณพ่อโทรหา ชื่อเล่น ผ่านเน็ตไม่ติด' in sh('dumpsys notification --noredact'), 30), f'the failed call was not told {diary()}'
    sh('dumpsys battery unplug; dumpsys battery set level 15'); assert until(lambda: 'แบตเหลือ 15%' in sh('dumpsys notification --noredact'), 30), diary()
    sh('dumpsys battery reset'); time.sleep(1); shot('59-family-trouble')
    sh(f'am start -n {FAM}/.MainActivity'); assert wait('แบตเหลือ 15%') and find('ยังมีอีก'), 'problems are written over'; shot('59b-family-problem')
    for _ in range(8):
        if not find('รับทราบ'): break
        tap('รับทราบ'); time.sleep(1)
    assert not find('แจ้งปัญหา') and 'แบตเหลือ 15%' not in sh('dumpsys notification --noredact').split('Notification List')[-1].split('mArchive')[0], 'it does not go away'; shot('59c-family-clean')
check('troubles of the elder phone reach the main phone', troubles)
hang_all()


def silence():
    """The elder's phone was last heard two hours ago and did not answer the last question. (It is linked with another code here, so it can not.)"""
    sh(f'input keyevent HOME; am force-stop {FAM}'); now = int(time.time() * 1000); f = f'/data/data/{FAM}/shared_prefs/family.xml'
    sh(f"sed -i -E 's/SP1-[A-Z0-9-]+/{code()}/; s/(name=.seen. value=.)[0-9]+/\\1{now - 7200000}/; s/<long name=.probe.[^>]*>//; s#</map>#<long name=\"probe\" value=\"{now - 3600000}\" /></map>#' {f}")
    assert pref2('probe') == str(now - 3600000) and pref2('seen') == str(now - 7200000), sh(f'cat {f}')
    sh(f'am start -n {FAM}/.MainActivity'); time.sleep(6); sh(f'am broadcast -n {FAM}/.Wake -a link')
    assert until(lambda: 'ขาดการติดต่อตั้งแต่' in sh('dumpsys notification --noredact'), 15), sh(f'cat {f}'); shot('60-family-silence')
def pref2(k): return (re.search(rf'name="{k}" value="([^"]*)"', sh(f'cat /data/data/{FAM}/shared_prefs/family.xml')) or [0, None])[1]
check('a silent elder phone is told to the main phone', silence)


def family_by_sim():
    """The elder's phone does not answer over the internet: the family phone goes on by SIM without another touch."""
    sh('input keyevent HOME'); net_clear(); sh(f'am start -n {FAM}/.MainActivity'); time.sleep(2); tap('โทรหาคุณพ่อ')
    assert until(lambda: 'SIM' in net_log(), 30), net_log()
    assert 'NOPAGE' not in net_log(), 'the call page did not hear that the call ended, it would stay'
    assert until(by_sim, 10), f'{net_log()} {calls()}'
check('family app goes on by SIM by itself', family_by_sim)
hang_all()


def server_gone():
    import fake_ntfy; fake_ntfy.up[0] = False
    assert until(lambda: diary().rstrip().split('\n')[-1].endswith('net offline'), 30), diary()
    home(); tap('โทรหา หนึ่ง'); assert until(by_sim, 6), 'waited for an internet that is not there'
    tap('วางสาย'); assert until(lambda: not calls()), calls()
    fake_ntfy.up[0] = True; assert until(lambda: 'net online' in diary().split('net offline')[-1], 70), diary()
    for m in fake_ntfy.seen: assert not any(k in m['message'] for k in ('candidate', 'sdp', N1, 'battery')), 'readable message'
    assert len(fake_ntfy.seen) > 5 and max(len(m['message']) for m in fake_ntfy.seen) < 4000, max(len(m['message']) for m in fake_ntfy.seen)
check('without the server calls go by SIM at once; messages are unreadable', server_gone)
hang_all()


section = 0
check('no crash before the restart', lambda: not crashed())


def reboot():
    prefs(); home(); adb('reboot'); time.sleep(20); adb('wait-for-device', t=240)
    assert until(lambda: sh('getprop sys.boot_completed') == '1', 240); time.sleep(15); adb('root'); time.sleep(3); adb('wait-for-device')
    assert wait('โทรหา หนึ่ง', 60), 'not on our page after restart'
    shot('13-after-restart')
    adb('emu', 'gsm', 'call', N1); assert wait('รับสาย', 20, True), 'no incoming page after restart'; tap('ไม่รับ')
section = 1


def notch():
    """The Redmi A1 has a camera in the top edge, and the bar of Android is hidden on our pages."""
    prefs(more=(1, 2, 3), hold=(1, 2, 3)); o = 'com.android.internal.display.cutout.emulation.tall'
    sh(f'cmd overlay enable {o}'); time.sleep(4); home(); time.sleep(2); shot('17-notch')
    b = find('โทรหา หนึ่ง', True); f = find('ไฟฉาย', True); assert b[1] > 90 and f[3] <= 1600, f'{b} {f}'
    sh(f'cmd overlay disable {o}'); time.sleep(4); home()
check('after a restart our page opens and calls still arrive', reboot)
check('page fits below a camera notch', notch)
section = 0
check('no crash', lambda: not crashed())
print('\n'.join(crashed()))
with open(f'{OUT}/results.txt', 'w') as f:
    for g, n, note in results: f.write(('PASS ' if g else 'FAIL ') + n + (' | ' + note if note else '') + '\n')
    f.write(adb('logcat', '-d', '-b', 'crash')[-6000:])
raise SystemExit(0 if all(r[0] for r in results) else 1)
