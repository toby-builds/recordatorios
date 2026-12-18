"""Prueba de punta a punta del aviso urgente, sin tocar el telefono.

Crea en el servidor dos recordatorios de prueba:

- uno que vence en 5 minutos (urgente): la app tiene que aplicarlo en el momento
  del aviso y dejar armada su alarma, sin que nadie abra la app;
- otro que vence en 2 horas (no urgente): la app no debe tocarlo, tiene que
  esperar su consulta de cada quince minutos.

Lo que se comprueba se lee del propio servidor (`GET /aplicado`), que es donde la
app reporta lo que aplico y a que hora dejo la alarma. No hace falta mirar el
telefono. Las dos filas de prueba se borran al final.

Uso:
    SYNC_URL=https://recordatorios-sync-v1.cesarronier.workers.dev \
    SYNC_TOKEN=<token del agente> python3 ci/prueba-urgente.py
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

URL = os.environ['SYNC_URL'].rstrip('/')
TOKEN = os.environ['SYNC_TOKEN']
MINUTO = 60_000
URGENTE_ESPERA_S = 150
NO_URGENTE_ESPERA_S = 90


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
            'User-Agent': 'recordatorios-prueba-urgente/1.0',
        },
    )
    try:
        with urllib.request.urlopen(peticion, timeout=30) as r:
            return r.status, json.loads(r.read().decode())
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read().decode() or '{}')


def aplicados():
    codigo, cuerpo = api('GET', '/aplicado')
    if codigo != 200:
        raise SystemExit(f'GET /aplicado respondio {codigo}: {cuerpo}')
    return {fila['id']: fila for fila in cuerpo.get('aplicados', [])}


def esperar_aplicado(uid, segundos):
    limite = time.time() + segundos
    while time.time() < limite:
        fila = aplicados().get(uid)
        if fila and fila.get('aplicado') == 1:
            return fila
        time.sleep(5)
    return None


def crear(titulo, due_at):
    uid = str(uuid.uuid4())
    codigo, cuerpo = api('POST', '/recordatorios', {
        'id': uid, 'title': titulo, 'dueAt': due_at, 'notes': '',
        'kind': 'personal', 'rule': 'none',
    })
    if codigo != 201:
        raise SystemExit(f'no se pudo crear la prueba: HTTP {codigo} {cuerpo}')
    return uid, cuerpo


def borrar(uid, rev):
    codigo, cuerpo = api('DELETE', f'/recordatorios/{uid}', {'rev': rev})
    return codigo, cuerpo


def main():
    ahora = int(time.time() * 1000)
    fallos = []

    print('1. Recordatorio de prueba que vence en 5 minutos (urgente)')
    uid_urgente, alta = crear('Prueba urgente (borrar)', ahora + 5 * MINUTO)
    print('   alta:', alta.get('seq'), 'urgente:', alta.get('urgente'), 'aviso:', alta.get('aviso'))
    if alta.get('urgente') is not True:
        fallos.append('el servidor no marco urgente un recordatorio a 5 minutos')
    if not (alta.get('aviso') or {}).get('ok'):
        fallos.append('el aviso de Google no salio: ' + str((alta.get('aviso') or {}).get('error')))

    print(f'2. Esperando a que el telefono lo aplique (hasta {URGENTE_ESPERA_S}s, sin tocarlo)')
    fila = esperar_aplicado(uid_urgente, URGENTE_ESPERA_S)
    if fila is None:
        fallos.append('el telefono no reporto el aviso urgente: o no llego, o no se aplico')
        print('   NO llego el reporte')
    else:
        due = fila.get('dueAt') or 0
        alarma = fila.get('alarma') or 0
        print(f"   aplicado a las {time.strftime('%H:%M:%S', time.localtime(fila['cuando'] / 1000))}"
              f" · fila {time.strftime('%H:%M', time.localtime(due / 1000))}"
              f" · alarma {time.strftime('%H:%M:%S', time.localtime(alarma / 1000)) if alarma else 'ninguna'}")
        if abs(due - (ahora + 5 * MINUTO)) > MINUTO:
            fallos.append('la hora que quedo en la fila del telefono no es la del servidor')
        if alarma == 0:
            fallos.append('el telefono aplico el cambio pero no dejo ninguna alarma armada')
        elif abs(alarma - due) > 15 * MINUTO:
            fallos.append('la alarma quedo lejos de la hora del recordatorio')

    print('3. Recordatorio de prueba que vence en 2 horas (no urgente)')
    uid_tranquilo, alta2 = crear('Prueba sin urgencia (borrar)', ahora + 120 * MINUTO)
    print('   alta:', alta2.get('seq'), 'urgente:', alta2.get('urgente'))
    if alta2.get('urgente') is not False:
        fallos.append('el servidor marco urgente un recordatorio a 2 horas')

    print(f'4. Comprobando que ese NO se aplica al momento ({NO_URGENTE_ESPERA_S}s)')
    time.sleep(NO_URGENTE_ESPERA_S)
    if uid_tranquilo in aplicados():
        fallos.append('el telefono aplico al momento un cambio que no era urgente')

    print('5. Borrando las dos filas de prueba')
    for uid, alta_n in ((uid_urgente, alta), (uid_tranquilo, alta2)):
        rev = (alta_n.get('item') or {}).get('rev', 1)
        codigo, cuerpo = borrar(uid, rev)
        print(f'   {uid[:8]}… DELETE {codigo}')
        if codigo != 200:
            fallos.append(f'no se pudo borrar la fila de prueba {uid}: HTTP {codigo}')

    print()
    if fallos:
        print('FALLA:')
        for fallo in fallos:
            print(' -', fallo)
        return 1
    print('BIEN: el urgente se aplico solo y con alarma; el otro espero su turno; pruebas borradas.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
