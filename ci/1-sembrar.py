"""Siembra recordatorios en la base de PRUEBAS del Worker para las capturas.

Habla con el Worker que indique SYNC_URL, con la clave de agente que la
compilacion pasa en AGENT_TOKEN. OJO: la base de pruebas aparte
(recordatorios-sync-ci) ya no existe, y hoy SYNC_URL apunta a la misma base que
el telefono de Toby. Por eso el script no siembra si detecta esa base.

Las horas se calculan en la zona del telefono (Caracas), no en la del runner,
que va en UTC. Cada dia usa identificadores nuevos para que las horas no se
queden viejas al repetir la corrida.
"""
import json
import os
import subprocess
import sys
import urllib.request
import uuid
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

URL = os.environ.get('SYNC_URL', 'https://recordatorios-sync-publico.cesarronier.workers.dev').rstrip('/')
# Bases que no se tocan desde CI: son las de verdad, no una de pruebas.
PROHIBIDAS = ('recordatorios-sync-publico.cesarronier.workers.dev',
              'recordatorios-sync-v1.cesarronier.workers.dev')
TOKEN = os.environ.get('AGENT_TOKEN', '')
ZONA = ZoneInfo('America/Caracas')
ESPACIO = uuid.UUID('6f1b1c2e-8a3d-4b6e-9a52-0d1f5c7b9e10')


def _id(clave):
    return str(uuid.uuid5(ESPACIO, clave))


def _post(cuerpo):
    datos = json.dumps(cuerpo).encode()
    peticion = urllib.request.Request(
        URL + '/recordatorios',
        data=datos,
        method='POST',
        headers={
            'Authorization': 'Bearer ' + TOKEN,
            'Content-Type': 'application/json',
            'Idempotency-Key': str(uuid.uuid4()),
            # Sin una firma de navegador, Cloudflare devuelve 403 a lo que no
            # parece un navegador; el Worker de pruebas esta detras de esa capa.
            'User-Agent': 'Recordatorios-CI/1.0 (GitHub Actions)',
            'Accept': 'application/json',
        },
    )
    with urllib.request.urlopen(peticion, timeout=20) as respuesta:
        return respuesta.status, respuesta.read().decode()


def _a_las(dias, hora, minuto):
    dia = datetime.now(ZONA).date() + timedelta(days=dias)
    return int(datetime(dia.year, dia.month, dia.day, hora, minuto, tzinfo=ZONA).timestamp() * 1000)


def diseno():
    """Lo que hace falta para las cinco capturas del diseño aprobado."""
    ahora = datetime.now(ZONA)
    # Si ya pasó la hora de hoy, el aviso se pone un par de horas adelante.
    hoy_tarde = ahora.hour >= 20
    plan = [
        ('hoy-grande', 'Terna de la Fecha 11', 0 if not hoy_tarde else 0, 'arbitral'),
        ('hoy-pequena', 'Pago tarjeta', 0, 'finanzas'),
        ('manana-1', 'Revisar el ecosistema', 1, 'personal'),
        ('manana-2', 'Irme a bañar', 1, 'personal'),
        ('proximo-1', 'Pastilla de la presión', 2, 'salud'),
        ('proximo-2', 'Oración de la noche', 3, 'personal'),
    ]
    horas = {
        'hoy-grande': (20, 0) if not hoy_tarde else (ahora.hour + 2, 0),
        'hoy-pequena': (22, 30) if not hoy_tarde else (ahora.hour + 3, 30),
        'manana-1': (9, 30),
        'manana-2': (7, 0),
        'proximo-1': (8, 0),
        'proximo-2': (18, 0),
    }
    creados = []
    for clave, titulo, dias, tipo in plan:
        hora, minuto = horas[clave]
        if dias == 0 and (hora, minuto) <= (ahora.hour, ahora.minute):
            continue
        # Una hora que se pasa de las 24 se va al dia siguiente.
        if hora >= 24:
            hora, dias = hora - 24, dias + 1
        cuerpo = {
            'id': _id('diseno-' + clave + '-' + ahora.date().isoformat()),
            'title': titulo,
            'dueAt': _a_las(dias, hora, minuto),
            'notes': '',
            'kind': tipo,
        }
        try:
            estado, _ = _post(cuerpo)
            creados.append(f'{titulo}: {estado}')
        except Exception as error:  # noqa: BLE001
            creados.append(f'{titulo}: FALLO {error}')
    return creados


def alarma(minutos=3):
    """Un recordatorio que suena en unos minutos, para la prueba de la alarma."""
    ahora = datetime.now(ZONA)
    cuando = ahora + timedelta(minutes=minutos)
    cuerpo = {
        'id': _id('alarma-' + ahora.strftime('%Y%m%d%H%M')),
        'title': 'Alarma de prueba',
        'dueAt': int(cuando.timestamp() * 1000),
        'notes': '',
        'kind': 'personal',
    }
    estado, _ = _post(cuerpo)
    return estado, cuando


def main():
    if not TOKEN:
        print('Sin AGENT_TOKEN: no se siembra nada.')
        return 1
    if any(p in URL for p in PROHIBIDAS):
        print('No se siembra: SYNC_URL apunta a la base real de Toby (' + URL + ').')
        print('La base de pruebas aparte ya no existe. Crea una antes de usar este script.')
        return 0
    for linea in diseno():
        print('sembrado ' + linea)
    return 0


if __name__ == '__main__':
    sys.exit(main())
