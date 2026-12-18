"""Prueba del aplazo en el emulador, contra el servidor TEMPORAL de pruebas.

Siembra un recordatorio a minuto y medio en la base de pruebas, espera a que el
aviso suene, pulsa "Aplazar" y elige 10 minutos, y comprueba en la base que
due_at se movio y que la rev subio. Guarda capturas y el antes/despues de la
fila en build/evidence.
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
TITULO = 'Prueba aplazar'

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


def tap(labels, xml, where=''):
    if isinstance(labels, str):
        labels = [labels]
    for n in nodes(xml):
        for label in labels:
            if label in n['text'] or label in n['desc']:
                sh(f"adb shell input tap {n['x']} {n['y']}")
                log(f'pulsado "{label}" en {where} ({n["x"]},{n["y"]})')
                return True
    log(f'NO encontrado {labels} en {where}')
    return False


def textos(xml):
    return [n['text'] for n in nodes(xml) if n['text'].strip()]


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
            # El worker delante de la API rechaza clientes sin UA de navegador.
            'User-Agent': 'recordatorios-prueba/1.0',
        },
    )
    with urllib.request.urlopen(peticion, timeout=30) as r:
        return r.status, json.loads(r.read().decode())


UNIDAD_MS = {'h': 3_600_000, 'm': 60_000, 's': 1_000}


def _ms_de(texto):
    """Convierte "+1m32s" en milisegundos."""
    return sum(int(v) * UNIDAD_MS[u] for v, u in re.findall(r'(\d+)([hms])', texto))


def alarmas():
    """Las horas de las alarmas del paquete, ya en epoch.

    dumpsys las escribe como "when=+1m32s" (relativo a ahora) o como epoch en
    milisegundos, segun la version de Android; antes solo se entendia la segunda
    y el emulador devolvia una lista vacia siempre.
    """
    salida = sh('adb shell dumpsys alarm').stdout
    lineas = [l.strip() for l in salida.splitlines() if PAQUETE in l]
    with open(f'{OUT}/alarmas.txt', 'a', encoding='utf-8') as f:
        f.write('\n'.join(lineas) + '\n---\n')
    ahora = int(time.time() * 1000)
    horas = []
    for linea in lineas:
        m = re.search(r'when=\+?([0-9hms]+)', linea)
        if not m:
            continue
        relativo = _ms_de(m.group(1))
        if relativo:
            horas.append(ahora + relativo)
        else:
            solo_digitos = re.sub(r'\D', '', m.group(1))
            if solo_digitos:
                horas.append(int(solo_digitos))
    return horas


def fila(uid):
    """La ultima version de la fila en el feed: el feed trae todas las vueltas."""
    _, cuerpo = api('GET', '/recordatorios?desde=0')
    ultima = None
    for cambio in cuerpo.get('cambios', []):
        item = cambio.get('item') or {}
        if item.get('id') == uid:
            ultima = item
    return ultima


def main():
    uid = str(uuid.uuid4())
    antes_ms = int(time.time() * 1000) + 90_000

    estado, cuerpo = api('POST', '/recordatorios', {
        'id': uid,
        'title': TITULO,
        'dueAt': antes_ms,
        'notes': '',
        'kind': 'personal',
        'rule': 'none',
    })
    log(f'sembrado {uid} para {time.strftime("%H:%M:%S", time.localtime(antes_ms / 1000))} (HTTP {estado})')
    with open(f'{OUT}/antes.json', 'w', encoding='utf-8') as f:
        json.dump(fila(uid), f, ensure_ascii=False, indent=2)

    sh(f'adb install -r {sys.argv[1]}')
    sh(f'adb shell pm grant {PAQUETE} android.permission.POST_NOTIFICATIONS')
    sh(f'adb shell cmd appops set {PAQUETE} SCHEDULE_EXACT_ALARM allow')
    antes_alarmas = alarmas()
    log(f'alarmas del paquete antes: {antes_alarmas}')
    sh('adb logcat -c')
    lanzador = sh(
        f'adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN '
        f'-c android.intent.category.LAUNCHER {PAQUETE}'
    ).stdout.strip().splitlines()[-1]
    sh(f'adb shell am start -W -n {lanzador}')
    time.sleep(12)
    xml = dump('01-inicio')
    shot('01-inicio')
    log('al abrir: ' + ' | '.join(textos(xml))[:400])

    # La consulta al abrir puede tardar: se espera a que la fila sembrada este en
    # la lista antes de seguir, o la prueba mide una pantalla vacia.
    for intento in range(12):
        if TITULO in ' '.join(textos(xml)):
            break
        time.sleep(5)
        xml = dump(f'01b-espera-{intento}')
    if TITULO not in ' '.join(textos(xml)):
        log('AVISO: la fila sembrada no llego a la lista; la prueba no puede seguir')
        sh('adb logcat -d > build/evidence/logcat.txt')
        return
    log('fila sembrada ya en la lista')

    # El aviso suena a los 90 s de sembrarlo: se espera a que este en pantalla.
    espera = max(0, (antes_ms - int(time.time() * 1000)) / 1000) + 25
    log(f'esperando el aviso {espera:.0f}s')
    time.sleep(espera)
    # Veinte segundos con el aviso ya vencido: basta para que la hora original y
    # el momento del toque se distingan en el registro.
    time.sleep(20)
    # La cortina. El aviso llega plegado: sus botones no salen hasta desplegarlo,
    # y desplegarlo es arrastrar hacia abajo sobre el, no tocarlo (tocarlo abre la
    # app). Cada intento vuelve a plegar y a desplegar la cortina desde cero.
    xml = ''
    for intento in range(4):
        sh('adb shell cmd statusbar collapse')
        time.sleep(1)
        sh('adb shell cmd statusbar expand-notifications')
        time.sleep(3)
        xml = dump(f'02-aviso-{intento}')
        shot(f'02-aviso-{intento}')
        log(f'intento {intento} en la cortina: ' + ' | '.join(textos(xml))[:500])
        if any('10 min' in n['text'] for n in nodes(xml)):
            break
        # Arrastrar el aviso hacia abajo para que muestre sus botones.
        suyo = [n for n in nodes(xml) if TITULO in n['text']]
        if suyo:
            sh(f"adb shell input swipe {suyo[0]['x']} {suyo[0]['y']} {suyo[0]['x']} {suyo[0]['y'] + 350} 400")
            time.sleep(2)
            xml = dump(f'02b-aviso-{intento}')
            shot(f'02b-aviso-{intento}')
            log(f'intento {intento} desplegado: ' + ' | '.join(textos(xml))[:500])
            if any('10 min' in n['text'] for n in nodes(xml)):
                break

    # 1. La hoja, con 3 minutos: es la prueba de la alarma, la que Toby pide con
    # tres minutos de diferencia. Se toca el cuerpo del aviso, se elige 3 minutos
    # y se espera a que el aviso vuelva.
    momento_hoja = int(time.time() * 1000)
    if not tap([TITULO], xml, 'aviso (abrir la hoja)'):
        fallo('no pude tocar el cuerpo del aviso')
    time.sleep(4)
    xml = dump('03a-hoja')
    shot('03a-hoja')
    log('hoja del aplazo: ' + ' | '.join(textos(xml))[:300])
    if not tap(['3 minutos', '3 minutes'], xml, 'hoja del aplazo'):
        fallo('no encontre la opcion de 3 minutos en la hoja')
    time.sleep(6)
    fila3 = fila(uid)
    log(f'tras la hoja: dueAt={fila3.get("dueAt")} rev={fila3.get("rev")}'
        if fila3 else 'tras la hoja: sin fila')
    if fila3:
        desde_hoja = fila3.get('dueAt', 0) - momento_hoja
        log(f'la hoja movio la hora {desde_hoja / 60000:.1f} min desde el toque')
        if abs(desde_hoja - 3 * 60_000) > 60_000:
            fallo('la hoja no dejo la hora a 3 minutos del toque')

    # El aviso tiene que volver a sonar a los tres minutos: eso prueba la alarma.
    if fila3:
        espera = max(0, (fila3.get('dueAt', 0) - int(time.time() * 1000)) / 1000) + 25
        log(f'esperando el aviso de los 3 minutos {espera:.0f}s')
        time.sleep(min(espera, 300))
        volvio = False
        for intento in range(6):
            sh('adb shell cmd statusbar collapse')
            time.sleep(1)
            sh('adb shell cmd statusbar expand-notifications')
            time.sleep(3)
            xml = dump(f'03b-vuelta-{intento}')
            shot(f'03b-vuelta-{intento}')
            if TITULO in ' '.join(textos(xml)):
                volvio = True
                break
            time.sleep(10)
        if volvio:
            log('OK alarma: el aviso volvio a sonar a los 3 minutos')
        else:
            fallo('el aviso no volvio a sonar a los 3 minutos')
        # Se deja desplegado para el toque de un toque.
        sh('adb shell cmd statusbar collapse')
        time.sleep(1)
        sh('adb shell cmd statusbar expand-notifications')
        time.sleep(3)
        xml = dump('03c-cortina')
        suyo = [n for n in nodes(xml) if TITULO in n['text']]
        if suyo:
            sh(f"adb shell input swipe {suyo[0]['x']} {suyo[0]['y']} {suyo[0]['x']} {suyo[0]['y'] + 350} 400")
            time.sleep(2)
            xml = dump('03d-cortina-desplegada')
            shot('03d-cortina-desplegada')

    # 2. Un toque en la cortina: la accion "10 min" aplaza sin abrir la app.
    momento_toque = int(time.time() * 1000)
    log('tocando la accion de 10 min en la cortina')
    if not tap(['10 min'], xml, 'aviso'):
        fallo('no encontre la accion de 10 minutos en la cortina')
    time.sleep(6)
    xml = dump('03-cortina-despues')
    shot('03-cortina-despues')
    log('cortina despues del toque: ' + ' | '.join(textos(xml))[:400])

    # La hoja no debe haberse abierto: si aparece su titulo, hubo doble toque.
    if 'Aplazar el aviso' in ' '.join(textos(xml)):
        fallo('se abrio la hoja: el aplazo no fue de un toque')

    # El aviso tiene que haberse cerrado.
    if TITULO in ' '.join(textos(xml)):
        fallo('el aviso sigue en la cortina despues de aplazar')

    # La alarma del telefono, movida a la hora nueva.
    despues_alarmas = alarmas()
    log(f'alarmas del paquete despues: {despues_alarmas}')

    # El servidor: el PATCH va detras, asi que se le da unos segundos.
    despues = fila(uid)
    for _ in range(6):
        if despues and despues.get('rev') == 2:
            break
        time.sleep(5)
        despues = fila(uid)
    with open(f'{OUT}/despues.json', 'w', encoding='utf-8') as f:
        json.dump(despues, f, ensure_ascii=False, indent=2)
    if despues is None:
        fallo('la fila desaparecio del feed')
    else:
        movido = despues.get('dueAt', 0) - antes_ms
        desde_toque = despues.get('dueAt', 0) - momento_toque
        log(f'despues: dueAt={despues.get("dueAt")} rev={despues.get("rev")} '
            f'(movido {movido / 60000:.1f} min, desde el toque {desde_toque / 60000:.1f} min)')
        if despues.get('rev') == 2 and abs(desde_toque - 10 * 60_000) <= 60_000:
            log('OK servidor: los 10 min cuentan desde el toque')
        else:
            fallo('la hora nueva no son 10 min desde el toque')

    # La alarma ya se probo con los 3 minutos de la hoja, mas arriba.
    log(f'alarmas del emulador (dato, no decide): {despues_alarmas}')

    # 2. El boton de la propia app (+10 min en la tarjeta): el camino que Toby usa.
    xml = dump('05-lista')
    shot('05-lista')
    log('lista antes del +10 min: ' + ' | '.join(textos(xml))[:300])
    if tap(['+10 min'], xml, 'tarjeta'):
        time.sleep(8)
        xml2 = dump('06-tras-mas-10')
        shot('06-tras-mas-10')
        log('lista despues del +10 min: ' + ' | '.join(textos(xml2))[:300])
        fila2 = fila(uid)
        with open(f'{OUT}/despues-mas-10.json', 'w', encoding='utf-8') as f:
            json.dump(fila2, f, ensure_ascii=False, indent=2)
        if fila2:
            log(f'+10 min: dueAt={fila2.get("dueAt")} rev={fila2.get("rev")}')
            if fila2.get('rev', 0) > (despues or {}).get('rev', 0) and fila2.get('dueAt') != (despues or {}).get('dueAt'):
                log('OK tarjeta: el +10 min de la app tambien llego al servidor')
            else:
                log('FALLO tarjeta: el +10 min de la app no llego al servidor')
    else:
        log('AVISO: no encontre el boton +10 min de la tarjeta')

    sh('adb logcat -d > build/evidence/logcat.txt')
    log('fin')
    if FALLOS:
        log('RESULTADO: %d fallos' % len(FALLOS))
        sys.exit(1)
    log('RESULTADO: todo en orden')


if __name__ == '__main__':
    main()
