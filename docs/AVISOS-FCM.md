# Avisos de Recordatorios por Firebase (el despertador de Google)

El 15 de diciembre de 2026 Toby aprobó cambiar la tubería de avisos para que la app no necesite
el servicio en primer plano con su notificación fija. Esto es lo que quedó hecho y lo que falta.

## Qué había antes

La app tenía `SyncService`, un servicio en primer plano con una notificación permanente que
consultaba el servidor **cada 45 segundos**. Su único trabajo era que un recordatorio creado
desde fuera llegara a tiempo para que la alarma local quedara programada. Ese aviso fijo, además,
era el que encendía el punto del icono.

## Qué hay ahora (1.6.6)

- **Fuera `SyncService`**: borrada la clase, su entrada del manifiesto y los permisos
  `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_DATA_SYNC`. Con él desaparece la notificación fija.
- **Dentro el aviso de Google**, solo en la variante `sync` (la que se publica a Toby):
  `data/sync/push/AvisosFcm.kt` recibe el mensaje, y al recibirlo pide **una sola bajada** con el
  mismo `BackgroundCheck` de cada quince minutos. El aviso que suena lo sigue pintando la app con
  su alarma, su canal y su tono: Firebase no pinta nada.
- **Suscripción**: al arrancar, `AvisosFcm.registrar()` pide el token y se apunta al tema
  **`recordatorios`**. Si el teléfono no tiene los servicios de Google, no hace nada.
- **Sin el plugin de Google Services**: la configuración va escrita en
  `data/sync/push/FirebaseConfig.kt`, con una ficha por paquete instalable
  (`com.toby.recordatorios`, `.debug`, `.releasetest`). El plugin se aplica al módulo entero y el
  sabor base (`de.jeanlucmakiola.agendula`) no está dado de alta en Firebase, así que tumbaba esa
  compilación. El archivo `app/google-services.json` queda como referencia de lo que hay en el
  proyecto, pero no lo usa el compilador.
- **La variante de F-Droid queda limpia**: `offline` no lleva la librería ni nada de Google. La
  dependencia es `syncImplementation` y el interruptor es `-PRECORDATORIOS_FCM=1` (el CI de la
  variante de Toby lo pasa como `ORG_GRADLE_PROJECT_RECORDATORIOS_FCM`).
- **Red de seguridad intacta**: la comprobación de cada quince minutos, la alarma exacta que se
  rearma sola y la pasada al abrir la app siguen igual.

## Lado del servidor

`worker-recordatorios/src/fcm.js` firma el token de Google con la llave de servidor y manda el
mensaje a FCM (API v1). La llave **no está en el repositorio**: se lee del secreto del worker
`FCM_SERVICE_ACCOUNT` (el JSON completo de la cuenta de servicio de Google del proyecto
`calendario-toby`). Sin ese secreto el envío devuelve `sin_llave` y no manda nada; el resto del
worker funciona igual.

- Cada alta, cambio o borrado de recordatorio manda un aviso de **datos**, sin bloque
  `notification`, para que despierte la app y sea ella la que programe su alarma.
- `POST /aviso` (con el mismo `Authorization: Bearer <token>`): manda un aviso suelto para
  comprobar que la llave sirve, sin crear ni tocar ningún recordatorio.
- El tema es **`recordatorios`**, distinto del `calendario` del calendario, para no mezclar avisos.

## Cómo se prueba

1. Compilar la variante `sync` con `ORG_GRADLE_PROJECT_RECORDATORIOS_FCM=1` e instalar el APK en
   el teléfono; abrir la app una vez.
   - La notificación permanente ya no debe aparecer.
   - En Ajustes del sistema, la app no debe tener ningún servicio en primer plano.
2. Con la app cerrada, crear un recordatorio desde el servidor.
   - Debe aparecer al abrir la app, y su aviso debe sonar a la hora que toca.
3. `ci/prueba-alarma.py` (workflow *llave y alarma*) comprueba en el emulador que **no** hay
   servicio en primer plano ni aviso permanente, y que el paquete declara el servicio de avisos.

## Límites que conviene saber

- **El emulador no sirve para probar el aviso**: las imágenes de prueba no traen los servicios de
  Google, así que la app no consigue token y no llega nada. Eso solo se prueba en el teléfono.
- **Teléfono con los servicios de Google**: el Tecno de Toby los tiene.
- **App forzada a cerrar**: Android no entrega avisos a una app detenida a la fuerza; para eso
  queda la comprobación de cada quince minutos y la alarma propia.

## Cambios urgentes (15 de diciembre de 2026)

Hasta hoy el aviso que llega por Google solo encolaba un trabajo de WorkManager, y en el
telefono de Toby ese trabajo se aplaza: el unico camino que debia ser inmediato usaba justo
el mecanismo que en ese telefono no es inmediato. Encima, la pasada que pedia tenia el freno
de un minuto (`MIN_GAP_MS`) y se descartaba en silencio si habia habido otra hacia menos de
sesenta segundos. Por eso un recordatorio movido de las 20:00 a las 20:53 no llego: el
telefono solo lo habria bajado en su consulta de cada quince minutos.

Ahora el aviso lleva marca de urgencia y la app decide con ella. El ritmo normal no cambia:
nada de consultar mientras la app esta abierta, y la revision de fondo sigue cada quince
minutos.

- **Urgente** (el recordatorio vence en los proximos 30 minutos, o vencio hace menos de una
  hora, que es lo que pasa al mover o borrar algo que ya iba a sonar): la app aplica el
  cambio dentro del mismo `onMessageReceived`, en linea y sin encolar nada. Baja el feed,
  escribe la fila, rearma la alarma y redibuja el widget antes de devolver. Topes cortos
  (5 s de conexion, 6 s de lectura) porque el servicio del aviso solo vive unos segundos.
- **No urgente**: no se toca nada. El cambio espera su consulta de cada quince minutos.

La app reporta al servidor lo que aplico y a que hora dejo la alarma (`POST /aplicado`), y
tambien cada pasada (`origen: pasada`, con el cursor). Eso es lo que permite probar de punta
a punta sin mirar el telefono: `GET /aplicado` devuelve las ultimas veinte filas.

`ci/prueba-urgente.py` hace la prueba completa contra el servidor: crea un recordatorio de
prueba a 5 minutos (urgente) y otro a 2 horas (no urgente), comprueba que el urgente se
aplica solo y con alarma armada, que el otro no se aplica al momento, y borra las dos filas.

Limites que siguen:

- Si el telefono no tiene el tema de Google apuntado (sin servicios de Google, o un arranque
  sin red), ningun aviso llega. Por eso la pasada de cada quince minutos vuelve a pedir token
  y tema cuando hace falta (`AvisosFcm.necesitaRegistro`).
- Si Android detiene la app a la fuerza, no hay aviso que valga: queda la consulta de cada
  quince minutos, que en ese estado tampoco corre.
- El aviso urgente solo se aplica cuando el telefono lo recibe: si no aparece la fila en
  `GET /aplicado` en un minuto, el aviso no llego.
