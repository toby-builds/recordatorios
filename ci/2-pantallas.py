"""Capturas del diseño aprobado el 13 dic 2026, en el emulador.

Saca las cinco pantallas que Toby aprobó —HOY, MAÑANA, PRÓXIMO, el menú de la
tarjeta y el panel de reprogramar— más la de una hecha al pie. Siembra antes sus
recordatorios en la base de pruebas, para que cada día tenga los suyos.

El emulador a veces saca un "no responde" del lanzador (Quickstep) encima de la
app. Se contesta "Esperar" y se sigue: no es nuestra app, y tapa la captura.
"""
import os
import re
import subprocess
import time
from pathlib import Path

import sembrar

PKG = os.environ.get('PACKAGE', 'com.toby.recordatorios')
evidencia = Path('build/evidence')
evidencia.mkdir(parents=True, exist_ok=True)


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
        bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if not bounds:
            continue
        yield (
            (texto.group(1) if texto else '').strip(),
            (desc.group(1) if desc else '').strip(),
            (int(bounds.group(1)) + int(bounds.group(3))) // 2,
            (int(bounds.group(2)) + int(bounds.group(4))) // 2,
        )


def cerrar_dialogos():
    for _ in range(3):
        xml = dump()
        if 'isn\'t responding' not in xml and 'no responde' not in xml:
            return
        for texto, _desc, x, y in nodos(xml):
            if texto.lower() in ('wait', 'esperar'):
                adb('shell', 'input', 'tap', str(x), str(y))
                time.sleep(2)
                break


def captura(nombre):
    cerrar_dialogos()
    with open(evidencia / nombre, 'wb') as salida:
        salida.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
    print('captura ' + nombre)


def captura_rapida(nombre):
    """Captura sin volcar antes la pantalla: el menú de la tarjeta se cierra
    solo en cuanto uiautomator vuelca el árbol, así que aquí se dispara directo."""
    with open(evidencia / nombre, 'wb') as salida:
        salida.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
    print('captura ' + nombre)


def tocar(objetivo, timeout=15, indice=0):
    """Toca el texto pedido. Con indice elige la enesima aparicion."""
    limite = time.time() + timeout
    while time.time() < limite:
        cerrar_dialogos()
        encontrados = [
            (x, y) for texto, desc, x, y in nodos(dump())
            if objetivo.lower() in texto.lower() or objetivo.lower() in desc.lower()
        ]
        if len(encontrados) > indice:
            x, y = encontrados[indice]
            adb('shell', 'input', 'tap', str(x), str(y))
            time.sleep(1.5)
            return True
        time.sleep(1.0)
    print('no encontré ' + objetivo)
    return False


def esperar_texto(objetivo, timeout=45):
    limite = time.time() + timeout
    while time.time() < limite:
        for texto, desc, _x, _y in nodos(dump()):
            if objetivo.lower() in texto.lower() or objetivo.lower() in desc.lower():
                return True
        time.sleep(2)
    return False


def abrir_app():
    launcher = shell('cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER ' + PKG).strip().splitlines()[-1]
    adb('shell', 'am', 'force-stop', PKG)
    time.sleep(1)
    adb('shell', 'am', 'start', '-n', launcher)
    time.sleep(6)


def cerrar_hoja():
    """Un toque arriba, en el velo, cierra el menú o el panel sin salir de la app."""
    adb('shell', 'input', 'tap', '360', '240')
    time.sleep(1.5)


def crear_desde_la_app(titulo):
    """Crea un recordatorio con el botón de crear de la app (hoy, próxima hora)."""
    if not tocar('Nuevo recordatorio', timeout=10):
        return False
    time.sleep(2)
    if not tocar('Ej: Tomar agua', timeout=10):
        adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
        return False
    adb('shell', 'input', 'text', titulo.replace(' ', '%s'))
    time.sleep(1)
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    time.sleep(1)
    if not tocar('Guardar', timeout=10):
        return False
    time.sleep(3)
    return True


def main():
    for linea in sembrar.diseno():
        print('sembrado ' + linea, flush=True)
    abrir_app()
    if not esperar_texto('Terna de la Fecha 11', timeout=60):
        print('no llegó el recordatorio sembrado a la lista; se crean dos desde la app', flush=True)
        for titulo in ('Terna de la Fecha 11', 'Pago tarjeta'):
            print('creado ' + titulo + ': ' + ('si' if crear_desde_la_app(titulo) else 'no'), flush=True)
        abrir_app()

    # 1. HOY, con la tarjeta grande y las pequeñas.
    captura('diseno-1-hoy.png')

    # 2. MAÑANA, con el azul.
    if tocar('MAÑANA'):
        time.sleep(1)
        captura('diseno-2-manana.png')

    # 3. PRÓXIMO, con el verde.
    if tocar('PRÓXIMO'):
        time.sleep(1)
        captura('diseno-3-proximo.png')

    # 4. El menú de cuatro, al tocar una tarjeta pequeña de hoy. La grande no
    # abre menú (sus tres renglones ya son las acciones), así que se prueba con
    # cada título hasta que salga el menú.
    if tocar('HOY'):
        time.sleep(1)
        abierto = False
        for titulo in ('Pago tarjeta', 'Terna de la Fecha 11', 'Revisar el ecosistema'):
            if tocar(titulo, timeout=6) and esperar_texto('10 minutos', timeout=6):
                abierto = True
                break
        if abierto:
            captura_rapida('diseno-4-menu.png')
            # 5. El panel de reprogramar, con Eliminar dentro.
            if tocar('Reprogramar'):
                captura_rapida('diseno-5-reprogramar.png')
                cerrar_hoja()
        else:
            print('no se abrió el menú de la tarjeta')

    # 6. Las mismas tres, de noche: el color del día sigue mandando.
    shell('cmd uimode night yes')
    time.sleep(2)
    abrir_app()
    esperar_texto('Terna de la Fecha 11', timeout=45)
    captura('diseno-6-hoy-oscuro.png')
    if tocar('MAÑANA'):
        time.sleep(1)
        captura('diseno-7-manana-oscuro.png')
    if tocar('PRÓXIMO'):
        time.sleep(1)
        captura('diseno-8-proximo-oscuro.png')
    shell('cmd uimode night no')
    time.sleep(2)

    # 7. Una hecha: se va al pie, en gris y tachada.
    abrir_app()
    esperar_texto('Terna de la Fecha 11', timeout=45)
    if tocar('Listo'):
        time.sleep(5)
        captura('diseno-9-listo.png')

    adb('shell', 'uiautomator', 'dump', '/sdcard/diseno.xml')
    adb('pull', '/sdcard/diseno.xml', str(evidencia / 'diseno.xml'))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
