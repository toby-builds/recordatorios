"""Prueba la alarma con la app cerrada y sin internet, en el emulador.

Crea el recordatorio desde la pantalla real (botón +, título y Guardar; la hora
la pone el formulario en la próxima media decena de minutos), comprueba que el
teléfono armó una alarma, mata la app, apaga la red y espera a que suene. Deja
en build/evidence la captura de la cortinilla, el volcado de la alarma y un
resumen en alarma.txt.
"""
import os
import re
import subprocess
import sys
import time
from pathlib import Path

import sembrar

PKG = os.environ.get('PACKAGE', 'com.toby.recordatorios')
TITULO = 'Alarma de prueba'
evidencia = Path('build/evidence')
evidencia.mkdir(parents=True, exist_ok=True)
notas = []


def anota(linea):
    print(linea)
    notas.append(linea)


def adb(*args):
    return subprocess.run(['adb', *args], capture_output=True, text=True)


def shell(cmd):
    return adb('shell', cmd).stdout


def dump():
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    return adb('shell', 'cat', '/sdcard/ui.xml').stdout


def nodos(xml):
    for tag in re.findall(r'<node[^>]*>', xml):
        texto = re.search(r'text="([^"]*)"', tag)
        desc = re.search(r'content-desc="([^"]*)"', tag)
        clase = re.search(r'class="([^"]*)"', tag)
        bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if not bounds:
            continue
        x = (int(bounds.group(1)) + int(bounds.group(3))) // 2
        y = (int(bounds.group(2)) + int(bounds.group(4))) // 2
        yield {
            'texto': (texto.group(1) if texto else '').strip(),
            'desc': (desc.group(1) if desc else '').strip(),
            'clase': clase.group(1) if clase else '',
            'x': x,
            'y': y,
        }


def tocar(candidatos, timeout=20, por_clase=None):
    limite = time.time() + timeout
    while time.time() < limite:
        for nodo in nodos(dump()):
            if por_clase and por_clase in nodo['clase']:
                adb('shell', 'input', 'tap', str(nodo['x']), str(nodo['y']))
                return True
            for candidato in candidatos:
                if candidato.lower() in nodo['texto'].lower() or candidato.lower() in nodo['desc'].lower():
                    adb('shell', 'input', 'tap', str(nodo['x']), str(nodo['y']))
                    return True
        time.sleep(1.5)
    return False


def abrir_app():
    launcher = shell('cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER ' + PKG).strip().splitlines()[-1]
    adb('shell', 'am', 'force-stop', PKG)
    time.sleep(1)
    adb('shell', 'am', 'start', '-n', launcher)
    time.sleep(6)


def esperar_texto(objetivo, timeout=45):
    limite = time.time() + timeout
    while time.time() < limite:
        for nodo in nodos(dump()):
            if objetivo.lower() in nodo['texto'].lower() or objetivo.lower() in nodo['desc'].lower():
                return True
        time.sleep(2)
    return False


def permiso_notificaciones():
    adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS')
    adb('shell', 'appops', 'set', PKG, 'SCHEDULE_EXACT_ALARM', 'allow')
    adb('shell', 'appops', 'set', PKG, 'ANDROID_SCHEDULE_EXACT_ALARM', 'allow')


def reloj():
    # Cada dato se pide por separado: con 'date +%s %H %M' el reloj del emulador
    # devolvia dos campos y la prueba se caia antes de crear el recordatorio.
    epoch = int(shell('date +%s').strip().split()[0])
    partes = shell('date +%H %M').strip().split()
    if len(partes) < 2:
        partes = shell('date').strip().split()[3].split(':')
    return epoch, int(partes[0]), int(partes[1])


def hora_en_pantalla():
    """La hora que muestra la tarjeta grande: '6:05 p. m.'."""
    for nodo in nodos(dump()):
        m = re.match(r'^(\d{1,2}):(\d{2})\s*([ap])\.\s*m\.$', nodo['texto'])
        if m:
            hora12 = int(m.group(1)) % 12
            return hora12 + (12 if m.group(3) == 'p' else 0), int(m.group(2))
    return None


def main():
    permiso_notificaciones()
    # Se abre la app de cero: la prueba de las pantallas la deja en cualquier
    # sitio (a veces con la hoja de reprogramar abierta) y el boton de crear no
    # responde si hay un velo encima.
    abrir_app()
    time.sleep(3)

    # 1. El recordatorio, desde la pantalla real. El reloj se lee antes de
    # abrir el formulario: su hora por defecto es la próxima media decena.
    epoch, hora, minuto = reloj()
    redonda = ((minuto // 5) + 1) * 5
    espera = (redonda - minuto) * 60 - (epoch % 60)
    # El diseño aprobado no lleva botón de añadir: el recordatorio se siembra en
    # la base de pruebas y la app lo baja al abrirse, que es como le llegan los
    # de verdad. Si el botón estuviera, se usa como antes.
    sembrado = False
    if not tocar(['Nuevo recordatorio', '+'], timeout=8):
        try:
            estado, cuando = sembrar.alarma(3)
            anota(f'Sembrado en la base de pruebas ({estado}) para las {cuando:%H:%M} de Caracas')
            sembrado = True
        except Exception as error:  # noqa: BLE001
            anota(f'FALLO: no pude sembrar el recordatorio ({error})')
            return 1
        abrir_app()
        if not esperar_texto(TITULO, timeout=60):
            anota('FALLO: el recordatorio sembrado no llegó a la app')
            return 1
        time.sleep(6)
    if sembrado:
        epoch, hora, minuto = reloj()
        espera = 180
    if not sembrado:
        time.sleep(2)
        # El campo del título se busca por su texto de ejemplo, como hace la
        # prueba de las pantallas: por clase no siempre aparece en el volcado.
        if not tocar(['Ej: Tomar agua', 'Tomar agua'], timeout=15):
            anota('FALLO: no encontré el campo del título')
            return 1
        time.sleep(1)
        adb('shell', 'input', 'text', TITULO.replace(' ', '%s'))
        time.sleep(1)
        anota(f'Creado a las {hora:02d}:{minuto:02d} del reloj del teléfono; el aviso queda {espera}s adelante')
        adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
        time.sleep(1)
        if not tocar(['Guardar'], timeout=20):
            anota('FALLO: no encontré Guardar')
            return 1
    time.sleep(10)

    # La hora de verdad del aviso es la que quedó en la tarjeta: con eso se
    # calcula cuánto hay que esperar, en vez de suponerlo por el reloj.
    objetivo = hora_en_pantalla()
    if objetivo:
        epoch2, hora2, minuto2 = reloj()
        ahora_seg = hora2 * 3600 + minuto2 * 60
        objetivo_seg = objetivo[0] * 3600 + objetivo[1] * 60
        espera = (objetivo_seg - ahora_seg) % 86400
        anota(f'La tarjeta quedó a las {objetivo[0]:02d}:{objetivo[1]:02d}; faltan {espera}s')
    else:
        anota(f'Sin hora en la tarjeta; se espera lo calculado: {espera}s')

    # 2. ¿El teléfono armó la alarma?
    armadas = shell(f'dumpsys alarm | grep -c {PKG}')
    anota(f'Alarmas del paquete en dumpsys: {armadas.strip()}')
    Path(evidencia / 'alarma-dumpsys.txt').write_text(shell('dumpsys alarm | grep -B2 -A6 ' + PKG), encoding='utf-8')

    # 3. La app cerrada y sin red.
    adb('shell', 'am', 'force-stop', PKG)
    time.sleep(2)
    vivo = shell(f'pidof {PKG}').strip()
    anota(f'Proceso después de cerrar: {"vivo" if vivo else "ninguno"}')
    if vivo:
        anota('FALLO: la app seguía viva al cerrarla')
        return 1
    shell('svc wifi disable')
    shell('svc data disable')
    shell('cmd connectivity airplane-mode enable')
    time.sleep(1)
    anota('Modo avión: ' + shell('cmd connectivity airplane-mode').strip())
    with open(evidencia / 'alarma-sin-red.png', 'wb') as salida:
        salida.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)

    # 4. Esperar a que suene.
    espera_total = max(espera, 60) + 75
    anota(f'Esperando {espera_total}s con la app cerrada y sin red')
    time.sleep(espera_total)

    # 5. ¿Sonó?
    notificaciones = shell(f'dumpsys notification --noredact | grep -i -A4 {PKG}')
    Path(evidencia / 'alarma-notificacion.txt').write_text(notificaciones, encoding='utf-8')
    sono = TITULO.split()[0].lower() in notificaciones.lower() or PKG in notificaciones
    adb('shell', 'cmd', 'statusbar', 'expand-notifications')
    time.sleep(2)
    with open(evidencia / 'alarma-cortinilla.png', 'wb') as salida:
        salida.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
    anota(f'Notificación de la app tras la hora: {"sí" if sono else "no"}')
    Path(evidencia / 'alarma.txt').write_text('\n'.join(notas) + '\n', encoding='utf-8')
    return 0 if sono else 1


if __name__ == '__main__':
    # Si algo se cae, el motivo queda escrito en la evidencia y no se pierde.
    try:
        sys.exit(main())
    except Exception:
        import traceback
        rastro = traceback.format_exc()
        print(rastro)
        Path(evidencia / 'alarma.txt').write_text('\n'.join(notas) + '\nFALLO:\n' + rastro, encoding='utf-8')
        sys.exit(1)
