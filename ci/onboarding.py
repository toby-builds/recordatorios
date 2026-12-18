"""Pasea la bienvenida y saca capturas, sin tocar la app: solo toca donde hay texto.

Se usa en el emulador de la compilación: busca por texto, nunca por coordenadas
fijas, para que siga sirviendo si cambia el diseño.
"""
import re
import subprocess
import sys
import time


def sh(*args):
    return subprocess.run(args, capture_output=True, text=True).stdout


def dump():
    sh('adb', 'shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    return sh('adb', 'shell', 'cat', '/sdcard/ui.xml')


def nodes(xml):
    for tag in re.findall(r'<node[^>]*>', xml):
        text = re.search(r'text="([^"]*)"', tag)
        bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if not text or not bounds or not text.group(1).strip():
            continue
        x = (int(bounds.group(1)) + int(bounds.group(3))) // 2
        y = (int(bounds.group(2)) + int(bounds.group(4))) // 2
        yield text.group(1).strip(), x, y


def tap_any(candidates, timeout=20):
    deadline = time.time() + timeout
    while time.time() < deadline:
        xml = dump()
        for text, x, y in nodes(xml):
            for candidate in candidates:
                if candidate.lower() in text.lower():
                    sh('adb', 'shell', 'input', 'tap', str(x), str(y))
                    time.sleep(1.5)
                    return text
        time.sleep(1)
    return None


def shot(name):
    with open(f'build/evidence/{name}.png', 'wb') as handle:
        handle.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)


STEPS = [
    'Empecemos', 'Crear lista', 'Permitir una temporización exacta', 'Continuar',
    'Terminar', 'Ahora no', 'Permitir', 'Allow', 'While using the app',
]

walked = []
for _ in range(14):
    tapped = tap_any(STEPS)
    if tapped is None:
        break
    walked.append(tapped)
    shot(f'bienvenida-{len(walked):02d}')

print('Pasos tocados: ' + ' | '.join(walked))
shot('inicio')

# Después de la bienvenida: la lista con sus tarjetas y la pantalla de crear.
tap_any(['Personal', 'Listas'])
shot('lista')
tap_any(['Nueva tarea', 'Añadir', 'Nuevo recordatorio'])
shot('crear')
visible = dump()
for wanted in ('Nuevo recordatorio', 'Personal', 'Fútbol', 'Salud', 'Eventos', 'Finanzas', 'Hoy', 'Próximo', 'Calendario'):
    print(f'{wanted}: {"sí" if wanted in visible else "no"}')
print('FIN')
