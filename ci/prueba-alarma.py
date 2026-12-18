"""Prueba de la alarma propia de consulta y del aviso de Google, en el emulador.

Abre la app una vez para que arme la alarma, la manda al fondo, siembra un aviso
en el servidor de pruebas y NO la vuelve a abrir. Si la alarma despierta el
proceso, la consulta trae la fila y el aviso suena solo. El intervalo en esta
compilacion es de un minuto (RECORDATORIOS_ALARM_MINUTES=1).

Desde la 1.6.6 la app ya NO trae servicio en primer plano ni notificacion fija:
el despertador es la alarma propia y el aviso de Google. Esta prueba comprueba
las dos cosas: que el servicio en primer plano no esta, y que el aviso suena con
el proceso cerrado.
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
TITULO = 'Prueba alarma sola'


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


def textos(xml):
    return [m for m in re.findall(r'text="([^"]*)"', xml) if m.strip()]


def api(metodo, ruta, cuerpo=None):
    datos = json.dumps(cuerpo).encode() if cuerpo is not None else None
    peticion = urllib.request.Request(
        URL + ruta,
        data=datos,
        method=metodo,
        headers={
            'Authorization': 'Bearer ' + TOKEN,
            'Idempotency-Key': str(uuid.uuid4()),
            'Content-Type': 'application/json',
            'User-Agent': 'recordatorios-prueba/1.0',
        },
    )
    with urllib.request.urlopen(peticion, timeout=30) as r:
        return r.status, json.loads(r.read().decode())


def pasadas():
    salida = sh('adb logcat -d').stdout
    return len(re.findall(r'pasada de sincronizacion', salida))


def servicio():
    """El servicio en primer plano de antes. Desde la 1.6.6 NO debe estar."""
    salida = sh('adb shell dumpsys activity services %s' % PAQUETE).stdout
    vivo = 'SyncService' in salida
    return vivo, [l.strip() for l in salida.splitlines() if 'SyncService' in l][:2]


def avisos_google():
    """El servicio que recibe los avisos de Google tiene que venir declarado."""
    salida = sh(f'adb shell dumpsys package {PAQUETE}').stdout
    return 'AvisosFcm' in salida or 'com.google.firebase.messaging' in salida


def notificacion_fija():
    """El aviso permanente de antes, por su texto."""
    salida = sh(f'adb shell dumpsys notification --noredact').stdout
    return 'sync_llave' in salida


def alarmas_del_paquete():
    salida = sh('adb shell dumpsys alarm').stdout
    return [l.strip() for l in salida.splitlines() if PAQUETE in l or 'SYNC_ALARM' in l]


def main():
    sh(f'adb install -r {sys.argv[1]}')
    sh(f'adb shell pm grant {PAQUETE} android.permission.POST_NOTIFICATIONS')
    sh(f'adb shell cmd appops set {PAQUETE} SCHEDULE_EXACT_ALARM allow')
    sh('adb logcat -c')
    lanzador = sh(
        f'adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN '
        f'-c android.intent.category.LAUNCHER {PAQUETE}'
    ).stdout.strip().splitlines()[-1]
    sh(f'adb shell am start -W -n {lanzador}')
    time.sleep(12)
    xml = dump('01-inicio')
    shot('01-inicio')
    log('al abrir: ' + ' | '.join(textos(xml))[:300])
    log(f'pasadas al abrir: {pasadas()}')
    for linea in alarmas_del_paquete()[:5]:
        log('alarma: ' + linea[:160])

    # Desde la 1.6.6 el servicio en primer plano no debe existir, y el aviso
    # permanente con el tampoco.
    vivo, lineas = servicio()
    log('servicio en primer plano: ' + ('SI (no deberia)' if vivo else 'no, correcto'))
    for l in lineas:
        log('servicio: ' + l[:160])
    fija = notificacion_fija()
    log('aviso permanente: ' + ('SI (no deberia)' if fija else 'no, correcto'))
    google = avisos_google()
    log('servicio de avisos de Google en el paquete: ' + ('si' if google else 'NO'))

    fallos = 0
    if vivo:
        fallos += 1
        log('FALLO: sigue habiendo servicio en primer plano')
    if fija:
        fallos += 1
        log('FALLO: sigue el aviso permanente')
    if not google:
        fallos += 1
        log('FALLO: el paquete no declara el servicio de avisos de Google')

    # La unica prueba que cuenta: recordatorio a 3 minutos, cerrar la app desde la
    # multitarea (matar el proceso, que no quede viva) y ver si suena igual.
    uid = str(uuid.uuid4())
    due = int(time.time() * 1000) + 180_000
    estado, _ = api('POST', '/recordatorios', {
        'id': uid, 'title': TITULO, 'dueAt': due, 'notes': '', 'kind': 'personal', 'rule': 'none',
    })
    log(f'sembrado {uid} para dentro de 180 s (HTTP {estado})')

    # La app tiene que enterarse antes de morir: la llave consulta cada 45 s.
    log('esperando a que la app traiga el aviso')
    time.sleep(60)

    # Cerrarla desde la multitarea: primero al fondo, luego matar el proceso.
    # "am kill" mata el proceso sin dejar la app en estado parado, que es lo que
    # hace cerrarla desde la multitarea; "am force-stop" cancelaria la alarma.
    sh('adb shell input keyevent 3')
    time.sleep(3)
    sh(f'adb shell am kill {PAQUETE}')
    time.sleep(3)
    vivo = sh(f'adb shell pidof {PAQUETE}').stdout.strip()
    tarea = sh(f'adb shell dumpsys activity activities | grep -c "{PAQUETE}/"').stdout.strip()
    # Desde la 1.6.2 la app trae un servicio en primer plano, y Android no deja
    # matar ese proceso al cerrar desde la multitarea: se cierra la pantalla, el
    # servicio sigue. Eso es lo que se busca, no un fallo. Lo que se comprueba es
    # que la tarea (la pantalla) ya no esta, y luego que el aviso llega igual.
    log(f'proceso tras cerrarla: {vivo or "muerto"} | referencias de tarea en pantalla: {tarea or "0"}')
    if not vivo:
        log('el proceso quedo muerto de verdad: la alarma tiene que despertarlo igual')

    espera = max(0, (due - int(time.time() * 1000)) / 1000) + 25
    log(f'esperando el aviso {espera:.0f}s con la app cerrada')
    time.sleep(min(espera, 240))

    nombres = ''
    for intento in range(6):
        sh('adb shell cmd statusbar expand-notifications')
        time.sleep(2)
        xml = dump(f'02-espera-{intento}')
        nombres = ' | '.join(textos(xml))
        vivo2 = sh(f'adb shell pidof {PAQUETE}').stdout.strip()
        log(f'{intento}: proceso={"vivo" if vivo2 else "muerto"} aviso={"si" if TITULO in nombres else "no"}')
        if TITULO in nombres:
            shot(f'03-aviso-{intento}')
            break
        sh('adb shell cmd statusbar collapse')
        time.sleep(10)

    if TITULO in nombres:
        log('SONO: el aviso llego a su hora con la app cerrada')
    else:
        log('NO SONO: el aviso no llego con la app cerrada')
        fallos += 1

    # La pantalla de inicio, para ver el icono de la app sin el punto de aviso.
    sh('adb shell cmd statusbar collapse')
    time.sleep(1)
    sh('adb shell input keyevent 3')
    time.sleep(4)
    shot('05-inicio-icono')
    log('captura de la pantalla de inicio guardada')
    # El telefono de prueba arranca sin el icono en la pantalla de inicio (solo
    # trae Galeria), asi que la foto que si ensena el icono de la app es la del
    # cajon de aplicaciones: se abre deslizando hacia arriba desde la barra.
    sh('adb shell input swipe 540 2200 540 700 300')
    time.sleep(4)
    shot('06-cajon-icono')
    log('captura del cajon de aplicaciones guardada')
    cajon = sh('adb shell uiautomator dump /sdcard/cajon.xml >/dev/null 2>&1; adb shell cat /sdcard/cajon.xml').stdout
    log('el cajon menciona Recordatorios: ' + ('si' if 'Recordatorios' in cajon else 'no'))
    canales = sh('adb shell dumpsys notification --noredact | grep -i "canShowBadge\|mShowBadge" | head -30').stdout.strip()
    log('estado de los canales: ' + canales.replace('\n', ' | ')[:500])

    sh('adb logcat -d > build/evidence/logcat.txt')
    log(f'pasadas totales: {pasadas()}')
    for linea in alarmas_del_paquete()[:5]:
        log('alarma final: ' + linea[:160])
    log('fin')
    if fallos:
        log('RESULTADO: %d fallos' % fallos)
        sys.exit(1)
    log('RESULTADO: todo en orden')


if __name__ == '__main__':
    main()
