"""Prueba de la serie diaria (1.6.2) en el emulador, contra el servidor de pruebas.

Siembra un aviso con regla FREQ=DAILY ya vencido, abre la app, pulsa Listo en su
tarjeta y comprueba en el servidor que la ocurrencia avanzo al dia siguiente con
la regla intacta. Es la prueba de que la repeticion produce la siguiente.
"""
import json
import os
import re
import subprocess
import sys
import time
import urllib.request
import uuid

OUT = 'build/evidence'
os.makedirs(OUT, exist_ok=True)
PAQUETE = 'com.toby.recordatorios'
URL = os.environ['SYNC_URL'].rstrip('/')
TOKEN = os.environ['SYNC_TOKEN']
TITULO = 'Prueba serie diaria'

FALLOS = []


def fallo(msg):
    FALLOS.append(msg)
    log('FALLO: ' + msg)


def sh(cmd):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True)


def log(msg):
    print(msg, flush=True)
    with open(f'{OUT}/pasos.txt', 'a', encoding='utf-8') as f:
        f.write(msg + '\n')


def shot(name):
    sh(f'adb exec-out screencap -p > {OUT}/{name}.png')


def dump(name):
    sh('adb shell uiautomator dump /sdcard/u.xml')
    sh(f'adb pull /sdcard/u.xml {OUT}/{name}.xml > /dev/null 2>&1')
    try:
        with open(f'{OUT}/{name}.xml', encoding='utf-8') as f:
            return f.read()
    except FileNotFoundError:
        return ''


def nodos(xml):
    out = []
    for m in re.finditer(r'<node[^>]*>', xml):
        tag = m.group(0)
        t = re.search(r'text="([^"]*)"', tag)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if b:
            out.append({'text': t.group(1) if t else '',
                        'x': (int(b.group(1)) + int(b.group(3))) // 2,
                        'y': (int(b.group(2)) + int(b.group(4))) // 2})
    return out


def tap(label, xml, where=''):
    for n in nodos(xml):
        if label in n['text']:
            sh(f"adb shell input tap {n['x']} {n['y']}")
            log(f'pulsado "{label}" en {where}')
            return True
    log(f'NO encontrado "{label}" en {where}')
    return False


def textos(xml):
    return [n['text'] for n in nodos(xml) if n['text'].strip()]


def api(metodo, ruta, cuerpo=None):
    datos = json.dumps(cuerpo).encode() if cuerpo is not None else None
    peticion = urllib.request.Request(URL + ruta, data=datos, method=metodo, headers={
        'Authorization': 'Bearer ' + TOKEN,
        'Idempotency-Key': str(uuid.uuid4()),
        'Content-Type': 'application/json',
        'User-Agent': 'recordatorios-prueba/1.0'})
    with urllib.request.urlopen(peticion, timeout=30) as r:
        return r.status, json.loads(r.read().decode())


def fila(uid):
    _, cuerpo = api('GET', '/recordatorios?desde=0')
    ultima = None
    for cambio in cuerpo.get('cambios', []):
        item = cambio.get('item') or {}
        if item.get('id') == uid:
            ultima = item
    return ultima


def main():
    uid = str(uuid.uuid4())
    # Noventa segundos por delante, como un aviso de verdad: una serie con la hora
    # ya pasada no aparece en la lista y la prueba se queda sin nada que pulsar.
    due = int(time.time() * 1000) + 90_000
    estado, _ = api('POST', '/recordatorios', {
        'id': uid, 'title': TITULO, 'dueAt': due, 'notes': '',
        'kind': 'personal', 'rule': 'FREQ=DAILY'})
    antes = fila(uid)
    log(f'sembrado {uid} con regla FREQ=DAILY para {time.strftime("%H:%M:%S", time.localtime(due / 1000))} (HTTP {estado})')
    log(f'antes: dueAt={antes.get("dueAt")} rev={antes.get("rev")} rule={antes.get("rule")}')
    with open(f'{OUT}/antes.json', 'w', encoding='utf-8') as f:
        json.dump(antes, f, ensure_ascii=False, indent=2)

    sh(f'adb install -r {sys.argv[1]}')
    sh(f'adb shell pm grant {PAQUETE} android.permission.POST_NOTIFICATIONS')
    lanzador = sh(f'adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN '
                  f'-c android.intent.category.LAUNCHER {PAQUETE}').stdout.strip().splitlines()[-1]
    sh(f'adb shell am start -W -n {lanzador}')
    time.sleep(14)

    xml = ''
    for intento in range(10):
        xml = dump(f'01-lista-{intento}')
        if TITULO in ' '.join(textos(xml)):
            break
        time.sleep(5)
    shot('02-lista')
    log('lista: ' + ' | '.join(textos(xml))[:400])
    if TITULO not in ' '.join(textos(xml)):
        fallo('la fila sembrada no llego a la lista')
        sh('adb logcat -d > build/evidence/logcat.txt')
        return

    if not tap('Listo', xml, 'tarjeta'):
        fallo('no encontre el boton Listo')
        sh('adb logcat -d > build/evidence/logcat.txt')
        return
    time.sleep(10)
    xml = dump('03-despues')
    shot('03-despues')
    log('lista despues de Listo: ' + ' | '.join(textos(xml))[:400])

    despues = fila(uid)
    with open(f'{OUT}/despues.json', 'w', encoding='utf-8') as f:
        json.dump(despues, f, ensure_ascii=False, indent=2)
    if not despues:
        fallo('la fila desaparecio del feed')
    else:
        avance = despues.get('dueAt', 0) - antes.get('dueAt', 0)
        log(f'despues: dueAt={despues.get("dueAt")} rev={despues.get("rev")} rule={despues.get("rule")} '
            f'(avance {avance / 3600000:.1f} h)')
        if despues.get('rule') == 'FREQ=DAILY' and 23 * 3600000 <= avance <= 25 * 3600000:
            log('OK: la serie produjo la ocurrencia del dia siguiente y conservo la regla')
        else:
            fallo('la serie no avanzo al dia siguiente o perdio la regla')

    sh('adb logcat -d > build/evidence/logcat.txt')
    log('fin')
    if FALLOS:
        log('RESULTADO: %d fallos' % len(FALLOS))
        sys.exit(1)
    log('RESULTADO: todo en orden')


if __name__ == '__main__':
    main()
