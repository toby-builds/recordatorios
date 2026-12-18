"""Exercise a clean Android install from its real UI, without injecting task data."""
import os
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree as ET

pkg = os.environ['PACKAGE']
proof = Path('build/evidence')


def adb(*args):
    return subprocess.check_output(['adb', *args], text=True, stderr=subprocess.STDOUT)


def tree():
    adb('shell', 'uiautomator', 'dump', '/sdcard/rec-test.xml')
    return ET.fromstring(adb('shell', 'cat', '/sdcard/rec-test.xml'))


def selector(*labels, timeout=20, required=True):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            for node in tree().iter('node'):
                if any(node.get(k, '').casefold() in labels for k in ('text', 'content-desc')):
                    return node
        except (subprocess.CalledProcessError, ET.ParseError):
            pass
        time.sleep(0.25)
    if required:
        raise AssertionError(f'Not visible: {labels}')


def tap(*labels, timeout=20, required=True):
    node = selector(*(v.casefold() for v in labels), timeout=timeout, required=required)
    if node is None:
        return False
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.attrib['bounds']))
    adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
    return True


def screenshot(name):
    with (proof / name).open('wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, check=True)


adb('shell', 'appops', 'set', pkg, 'SCHEDULE_EXACT_ALARM', 'allow')
adb('shell', 'pm', 'grant', pkg, 'android.permission.POST_NOTIFICATIONS')
tap('Get started')
tap('Enable reminders')
tap('Create list')
tap('Continue')
# The last onboarding step scrolls; at 320x640 the Finish button is initially off screen.
for _ in range(5):
    if tap('Finish', required=False, timeout=3):
        break
    adb('shell', 'input', 'swipe', '160', '535', '160', '190', '260')
else:
    raise AssertionError('Finish not visible after scrolling')
adb('shell', 'am', 'start', '-a', 'android.intent.action.SEND', '-t', 'text/plain', '--es',
    'android.intent.extra.TEXT', 'Recordatorios-ci', '-n', pkg + '/de.jeanlucmakiola.agendula.MainActivity')
selector('when')
assert not selector('starts', 'start', timeout=4, required=False), 'Start is not collapsed'
tap('Set')
tap('Tomorrow')
tap('Morning')
assert any('Next alert:' in n.get('text', '') for n in tree().iter('node')), 'No readable preview'
screenshot('editor-cuando.png')
tap('Save')
assert not selector('could not schedule the alert', timeout=6, required=False), 'App reported it did not schedule'
adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
dump = adb('shell', 'dumpsys', 'alarm')
(proof / 'android-alarms.txt').write_text(dump)
assert any(pkg in line and ('agendula://reminder/' in line or 'DueReminderReceiver' in line)
           for line in dump.splitlines()), 'Android did not list the app reminder alarm'
