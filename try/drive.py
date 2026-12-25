"""يفتح التطبيق على محاكي ويقارن اللي على الشاشة بالـmanifest: الأسماء والترتيب، وتنزيل فيديو، والتحديث من نسخة قديمة."""
import json, os, re, subprocess as sp, sys, time
P = 'com.stonx.turkish'
C = f'/sdcard/Android/data/{P}/files/content'
KIND = {'VIDEO': 'فيديو', 'AUDIO': 'صوت', 'PDF': 'PDF', 'IMAGE': 'صورة', 'DOC': 'مستند'}
items = json.load(open('app/src/main/assets/manifest.json'))['items']
SKIP = {'مشاركة', '⬇', '🎬', '🎧', '📄', '🖼️', '📝'}  # صف مقصوص من فوق: عنوانه مش ظاهر
T = time.time()

def adb(*a): r = sp.run(['adb', *a], capture_output=True, text=True); return r.stdout + r.stderr
def sh(c): return adb('shell', c)
def say(*a): print(int(time.time() - T), *a, flush=True)
def shot(n): open(f'out/{n}.png', 'wb').write(sp.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def nodes():
    sh('rm -f /sdcard/u.xml; timeout 25 uiautomator dump /sdcard/u.xml')
    out = []
    for n in re.findall(r'<node [^>]*>', sh('cat /sdcard/u.xml')):
        a = dict(re.findall(r'([\w-]+)="([^"]*)"', n))
        if a.get('text'): out.append((a['text'], *map(int, re.findall(r'\d+', a['bounds']))))
    return out
def events(): return sh("logcat -d -b all | grep -E 'FATAL EXCEPTION|ExoPlaybackException|am_crash|am_anr|(wm_relaunch|wm_destroy|wm_create|am_proc_died|configuration_changed).*' | grep -E 'turkish|configuration_changed|FATAL|Exo' | tail -25")
def fail(m): shot('failed'); say('FAILED', m, [n[0] for n in nodes()]); print(events()); sys.exit(1)
def find(what, wait=20, scroll=False):
    end = time.time() + wait
    while time.time() < end:
        hit = [n for n in nodes() if n[0] == what or (not scroll and what in n[0])]
        if hit: return hit[0]
        if scroll: swipe()
    fail('not found: ' + what)
def tap(n): sh(f'input tap {(n[1] + n[3]) // 2} {(n[2] + n[4]) // 2}'); time.sleep(1.2)
def swipe(): sh('input swipe 540 1750 540 950 700'); time.sleep(.5)
def start(): say(sh(f'am start -W -n {P}/.MainActivity').split()[-1]); find('المحاضرة 01', 120)

def read_lecture():
    """كل الصفوف بالترتيب: (القسم، العنوان، النوع)."""
    rows, seen, sec, still = [], set(), None, 0
    while still < 2:
        N, new = nodes(), 0
        for i, n in enumerate(N):
            if n[0] in ('التحضير', 'الجمل'): sec = n[0]
            elif n[0].startswith('تحضير: '): fail('the app went back to the list by itself')
            elif i and '  •  ' in n[0] and N[i - 1][0] not in SKIP and not N[i - 1][0].startswith('المحاضرة '):
                key = (N[i - 1][0], n[0])
                if key not in seen: seen.add(key); new += 1; rows.append((sec, N[i - 1][0], n[0].split('  •  ')[0]))
        still = 0 if new else still + 1
        swipe()
    return rows

adb('root'); time.sleep(3); adb('wait-for-device'); os.makedirs('out', exist_ok=True)
sh('settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000; svc power stayon true; input keyevent 224; wm dismiss-keyguard')
say(adb('install', sys.argv[1]).strip()); start()
time.sleep(30)  # المحاكي بيكمّل تجهيز الواجهة بعد أول تشغيل
print(events()); sh(f'am force-stop {P}; logcat -b all -c'); start(); shot('00-list')

for n in range(1, 16):
    want = [('التحضير' if '/الملفات' in i['path'] else 'الجمل', i['title'], KIND[i['kind']]) for i in items if i['path'].startswith(f'Lecture_{n:02d}/')]
    tap(find(f'المحاضرة {n:02d}', 60, scroll=True)); time.sleep(1); shot(f'{n:02d}')
    got = read_lecture(); shot(f'{n:02d}-end')
    if got != want: fail(f'lecture {n}\nwant {want}\ngot  {got}')
    say('OK lecture', n, len(got), 'files'); sh('input keyevent 4'); time.sleep(1)

# كل الملفات المدمجة اتفكت بحجمها
sizes = dict(l.split('|')[::-1] for l in sh(f"cd {C} && find . -type f -exec stat -c '%s|%n' {{}} +").splitlines() if '|' in l)
bad = [i['path'] for i in items if i['bundled'] and sizes.get('./' + i['path']) != str(i['size'])]
if bad: fail(f'unpacked: {bad}')
say('OK unpacked', sum(i['bundled'] for i in items))

# تحديث من نسخة قديمة: الملفات الجديدة لازم تتفك
pic = f"{C}/{next(i['path'] for i in items if i['kind'] == 'IMAGE')}"
sh(f"am force-stop {P}; rm '{pic}'; run-as {P} sed -i s/base_ready_v2/base_ready_v1/ shared_prefs/content.xml"); start()
if 'No such' in sh(f"ls '{pic}'"): fail('update did not unpack the new file')
say('OK update from an older version')

# نزّل أول فيديو وشغّله
tap(find('المحاضرة 11', 60, scroll=True)); v = next(i for i in items if i.get('asset', '').startswith('L11_'))
tap(find('اضغط للتنزيل')); end = time.time() + 180
while sh(f"stat -c %s '{C}/{v['path']}'").strip() != str(v['size']):
    if time.time() > end: fail('download')
    time.sleep(2)
time.sleep(2); say('OK downloaded', v['asset']); tap([n for n in nodes() if n[0] == v['title']][0]); time.sleep(8); shot('play')
log = events(); print(log)
if any(x in log for x in ('FATAL', 'am_crash', 'am_anr', 'ExoPlaybackException')): fail('crash')
say('ALL OK')
