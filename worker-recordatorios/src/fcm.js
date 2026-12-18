// Envio de avisos por Firebase Cloud Messaging (API v1). Copia del que ya funciona en el
// calendario, con el tema cambiado a 'recordatorios' para no mezclar los avisos.
//
// La llave del servidor NO va escrita aqui ni en el repositorio: llega como secreto del worker
// (FCM_SERVICE_ACCOUNT, el JSON completo de la cuenta de servicio de Google) y solo se usa para
// firmar el token de acceso. La llave vive en la boveda; aqui se lee del entorno.
//
// El mensaje va sin bloque "notification": es un aviso de datos para que la app despierte y
// aplique el cambio. El aviso que suena en el telefono lo sigue pintando la app con su alarma
// de siempre (mismo trino), no Firebase.

const URL_TOKEN = 'https://oauth2.googleapis.com/token';
const URL_ENVIO = 'https://fcm.googleapis.com/v1/projects';
const ALCANCE = 'https://www.googleapis.com/auth/firebase.messaging';
const TEMA_POR_DEFECTO = 'recordatorios';
const MARGEN_SEGUNDOS = 300;

// El token de Google dura una hora: se guarda y se renueva cinco minutos antes.
let guardado = { token: '', vence: 0, cuenta: '' };

function aBase64Url(entrada) {
  const bytes = entrada instanceof Uint8Array ? entrada : new TextEncoder().encode(entrada);
  let binario = '';
  for (let i = 0; i < bytes.length; i++) {
    binario += String.fromCharCode(bytes[i]);
  }
  return btoa(binario).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function llavePrivada(pem) {
  const limpio = String(pem || '')
    .replace('-----BEGIN PRIVATE KEY-----', '')
    .replace('-----END PRIVATE KEY-----', '')
    .replace(/\s+/g, '');
  const binario = atob(limpio);
  const bytes = new Uint8Array(binario.length);
  for (let i = 0; i < binario.length; i++) {
    bytes[i] = binario.charCodeAt(i);
  }
  return bytes;
}

/** Lee la llave del entorno. Si no esta, devuelve null y el aviso no sale (no se inventa nada). */
export function cuentaDeServicio(env) {
  const crudo = env && env.FCM_SERVICE_ACCOUNT;
  if (!crudo) return null;
  try {
    const datos = typeof crudo === 'string' ? JSON.parse(crudo) : crudo;
    if (!datos || !datos.client_email || !datos.private_key || !datos.project_id) return null;
    return datos;
  } catch (e) {
    return null;
  }
}

async function firmar(cuenta) {
  const ahora = Math.floor(Date.now() / 1000);
  const cabecera = { alg: 'RS256', typ: 'JWT' };
  const cuerpo = {
    iss: cuenta.client_email,
    scope: ALCANCE,
    aud: URL_TOKEN,
    iat: ahora,
    exp: ahora + 3600,
  };
  const sinFirma = aBase64Url(JSON.stringify(cabecera)) + '.' + aBase64Url(JSON.stringify(cuerpo));
  const llave = await crypto.subtle.importKey(
    'pkcs8',
    llavePrivada(cuenta.private_key),
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const firma = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', llave, new TextEncoder().encode(sinFirma));
  return sinFirma + '.' + aBase64Url(new Uint8Array(firma));
}

/** Token de acceso de Google, cacheado en memoria del worker. */
export async function tokenDeAcceso(env) {
  const cuenta = cuentaDeServicio(env);
  if (!cuenta) return null;
  const ahora = Math.floor(Date.now() / 1000);
  if (guardado.token && guardado.cuenta === cuenta.client_email && guardado.vence - MARGEN_SEGUNDOS > ahora) {
    return guardado.token;
  }
  const jwt = await firmar(cuenta);
  const respuesta = await fetch(URL_TOKEN, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: 'grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=' + encodeURIComponent(jwt),
  });
  if (!respuesta.ok) {
    const texto = (await respuesta.text()).slice(0, 300);
    throw new Error('token ' + respuesta.status + ': ' + texto);
  }
  const datos = await respuesta.json();
  guardado = {
    token: String(datos.access_token || ''),
    vence: ahora + Number(datos.expires_in || 3600),
    cuenta: cuenta.client_email,
  };
  return guardado.token || null;
}

/**
 * Manda un aviso al tema. Devuelve { ok, id } o { ok:false, error }.
 * Los datos van todos como texto, que es lo que acepta FCM.
 */
export async function enviarAviso(env, aviso) {
  const cuenta = cuentaDeServicio(env);
  if (!cuenta) {
    return { ok: false, error: 'sin_llave' };
  }
  const tema = String((aviso && aviso.tema) || TEMA_POR_DEFECTO).slice(0, 60);
  const destino = String((aviso && aviso.token) || '').trim();
  const datos = {};
  const entrada = (aviso && aviso.datos) || {};
  for (const clave of Object.keys(entrada)) {
    const valor = entrada[clave];
    if (valor === null || valor === undefined) continue;
    datos[String(clave).slice(0, 60)] = String(valor).slice(0, 3800);
  }
  if (aviso && aviso.titulo) datos.titulo = String(aviso.titulo).slice(0, 120);
  if (aviso && aviso.cuerpo) datos.cuerpo = String(aviso.cuerpo).slice(0, 400);

  let token;
  try {
    token = await tokenDeAcceso(env);
  } catch (e) {
    return { ok: false, error: 'token_fallido' };
  }
  if (!token) {
    return { ok: false, error: 'sin_llave' };
  }

  // Con token va directo al aparato; sin token, al tema. El resto del mensaje es igual.
  const mensaje = {
    message: {
      ...(destino ? { token: destino } : { topic: tema }),
      data: datos,
      android: { priority: 'high', ttl: '3600s' },
    },
  };
  const respuesta = await fetch(URL_ENVIO + '/' + cuenta.project_id + '/messages:send', {
    method: 'POST',
    headers: {
      authorization: 'Bearer ' + token,
      'content-type': 'application/json; charset=utf-8',
    },
    body: JSON.stringify(mensaje),
  });
  if (!respuesta.ok) {
    const texto = (await respuesta.text()).slice(0, 300);
    return { ok: false, error: 'fcm_' + respuesta.status + ': ' + texto };
  }
  const respuestaJson = await respuesta.json().catch(() => ({}));
  return { ok: true, id: String((respuestaJson && respuestaJson.name) || ''), destino: destino ? 'token' : 'tema', tema };
}
