"""Prueba de la repeticion en la 1.6.0, en el emulador.

Crea un recordatorio con "Lunes a viernes" desde la pantalla de la app, deja
captura del selector abierto, y despues pulsa "Listo" para ver si la serie
avanza. Guarda capturas, volcados de pantalla y un registro de los pasos.
"""
import os
import re
import subprocess
import sys
import time

OUT = 'build/evidence'
os.makedirs(OUT, exist_ok=True)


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
    sh(f'adb pull /sdcard/u.xml {OUT}/{name}.xml')
    try:
        with open(f'{OUT}/{name}.xml', encoding='utf-8') as f:
            return f.read()
    except FileNotFoundError:
        return ''


def nodes(xml):
    out = []
    for m in re.finditer(r'<node[^>]*>', xml):
        tag = m.group(0)
        t = re.search(r'text="([^"]*)"', tag)
        d = re.search(r'content-desc="([^"]*)"', tag)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if b:
            out.append({
                'text': t.group(1) if t else '',
                'desc': d.group(1) if d else '',
                'x': (int(b.group(1)) + int(b.group(3))) // 2,
                'y': (int(b.group(2)) + int(b.group(4))) // 2,
            })
    return out


def tap(label, xml, where='', exact=False):
    for n in nodes(xml):
        ok = (n['text'] == label) if exact else (label in n['text'])
        if ok or label in n['desc']:
            sh(f"adb shell input tap {n['x']} {n['y']}")
            log(f'pulsado "{label}" en {where} ({n["x"]},{n["y"]})')
            return True
    log(f'NO encontrado "{label}" en {where}')
    return False


def texts(xml):
    return [n['text'] for n in nodes(xml) if n['text'].strip()]


def main():
    package = 'com.toby.recordatorios'
    sh(f'adb install -r {sys.argv[1]}')
    sh('adb logcat -c')
    launcher = sh(f'adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN '
                  f'-c android.intent.category.LAUNCHER {package}').stdout.strip().splitlines()[-1]
    sh(f'adb shell am start -W -n {launcher}')
    time.sleep(10)
    xml = dump('01-inicio')
    shot('01-inicio')
    log('al abrir: ' + ' | '.join(texts(xml))[:500])

    # 1. Abrir el formulario.
    if not (tap('Nuevo', xml, 'boton crear') or tap('Nueva', xml, 'boton crear')):
        log('AVISO: no encontre el boton de crear')
    time.sleep(3)
    xml = dump('02-formulario')
    shot('02-formulario')
    log('formulario: ' + ' | '.join(texts(xml))[:500])

    # 2. Titulo.
    tap('Ej: Tomar agua', xml, 'campo titulo')
    time.sleep(1)
    sh('adb shell input text "Prueba%srepetir"')
    time.sleep(1)
    sh('adb shell input keyevent 111')
    time.sleep(1)
    xml = dump('03-titulo')
    log('tras escribir: ' + ' | '.join(texts(xml))[:400])

    # 3. Abrir el desplegable de repeticion y elegir "Lunes a viernes".
    if not tap('Una sola vez', xml, 'repeticion'):
        sh('adb shell input keyevent 4')
        time.sleep(1)
        xml = dump('03b-titulo')
        tap('Una sola vez', xml, 'repeticion (segundo intento)')
    time.sleep(2)
    xml = dump('04-menu')
    shot('04-menu')
    log('menu de repeticion: ' + ' | '.join(texts(xml))[:500])
    tap('Lunes a viernes', xml, 'menu de repeticion')
    time.sleep(2)
    xml = dump('05-elegida')
    shot('05-elegida')
    log('con la repeticion elegida: ' + ' | '.join(texts(xml))[:400])

    # 4. Guardar (si el teclado tapa el boton, se cierra o se sube la hoja).
    for intento in range(3):
        if 'Guardar' in xml:
            break
        log(f'Guardar no visible, intento {intento + 1}')
        sh('adb shell input keyevent 111' if intento == 0 else 'adb shell input swipe 540 1700 540 1000 300')
        time.sleep(2)
        xml = dump(f'05b-guardar-{intento}')
    tap('Guardar', xml, 'hoja')
    time.sleep(5)
    xml = dump('06-lista')
    shot('06-lista')
    log('lista despues de guardar: ' + ' | '.join(texts(xml))[:600])

    # 5. Listo: pulsar el boton de la tarjeta y ver si la serie avanza.
    if tap('Listo', xml, 'tarjeta'):
        time.sleep(5)
        xml = dump('07-despues-de-listo')
        shot('07-despues-de-listo')
        log('despues de Listo: ' + ' | '.join(texts(xml))[:600])
    else:
        shot('07-sin-listo')
        log('AVISO: no encontre el boton Listo')

    sh('adb logcat -d > build/evidence/logcat.txt')
    log('fin')


if __name__ == '__main__':
    main()
