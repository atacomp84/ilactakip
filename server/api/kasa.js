// Şifreli yedek kasası. Telefon veriyi göndermeden önce şifreler; anahtar sunucuya hiç gelmez.
//
// X-Kasa: kasanın gizli kimliği (64 hex). Bunu bilen okuyabilir, ama yalnızca şifreli veriyi görür.
// X-Yaz:  yazma anahtarı (64 hex). Değiştirmek ve silmek için gerekir.
// İkisi de veritabanında yalnızca SHA-256 özeti olarak durur ve adres satırına yazılmaz.
import { createHash, timingSafeEqual } from 'node:crypto';
import pg from 'pg';

const HEX = /^[0-9a-f]{64}$/;
const PHOTO = /^[0-9a-f-]{36}$/;
const MAX_DATA = 256 * 1024;
const MAX_PHOTO = 400 * 1024;
const MAX_PHOTOS = 40;
const MAX_VAULTS = 500;

let ready;
function db() {
  ready ??= (async () => {
    const pool = new pg.Pool({ connectionString: process.env.DATABASE_URL, max: 2 });
    await pool.query(`
      CREATE TABLE IF NOT EXISTS kasa (
        id bytea PRIMARY KEY,
        yaz bytea NOT NULL,
        surum integer NOT NULL,
        veri bytea NOT NULL,
        guncellendi timestamptz NOT NULL DEFAULT now()
      );
      CREATE TABLE IF NOT EXISTS foto (
        kasa bytea NOT NULL REFERENCES kasa(id) ON DELETE CASCADE,
        ad text NOT NULL,
        veri bytea NOT NULL,
        PRIMARY KEY (kasa, ad)
      );`);
    return pool;
  })().catch((e) => { ready = undefined; throw e; });
  return ready;
}

const sha = (s) => createHash('sha256').update(s).digest();
const reply = (status, body = null, headers = {}) =>
  new Response(body, { status, headers: { 'Cache-Control': 'no-store', ...headers } });
const binary = (b, headers) => reply(200, b, { 'Content-Type': 'application/octet-stream', ...headers });

async function handle(request, write, run) {
  const id = request.headers.get('x-kasa') ?? '';
  const key = request.headers.get('x-yaz') ?? '';
  if (!HEX.test(id) || (write && !HEX.test(key))) return reply(401);
  const photo = new URL(request.url).searchParams.get('foto');
  if (photo !== null && !PHOTO.test(photo)) return reply(400);
  try {
    return await run(await db(), sha(id), write ? sha(key) : null, photo);
  } catch (e) {
    console.error('kasa', e.code ?? e.name);
    return reply(500);
  }
}

async function allowed(pool, id, key) {
  const { rows } = await pool.query('SELECT yaz FROM kasa WHERE id = $1', [id]);
  if (!rows.length) return null;
  return timingSafeEqual(rows[0].yaz, key);
}

async function read(request, max) {
  if (Number(request.headers.get('content-length') ?? 0) > max) return null;
  const b = Buffer.from(await request.arrayBuffer());
  return b.length > 0 && b.length <= max ? b : null;
}

export function GET(request) {
  return handle(request, false, async (pool, id, _, photo) => {
    if (photo) {
      const { rows } = await pool.query('SELECT veri FROM foto WHERE kasa = $1 AND ad = $2', [id, photo]);
      return rows.length ? binary(rows[0].veri) : reply(404);
    }
    const { rows } = await pool.query('SELECT surum, veri FROM kasa WHERE id = $1', [id]);
    return rows.length ? binary(rows[0].veri, { 'X-Surum': String(rows[0].surum) }) : reply(404);
  });
}

// X-Surum: telefonun bildiği son sürüm (yeni kasa için 0). Tutmazsa 409 döner, telefon önce okur.
export function PUT(request) {
  return handle(request, true, async (pool, id, key, photo) => {
    const ok = await allowed(pool, id, key);
    if (ok === false) return reply(403);
    const body = await read(request, photo ? MAX_PHOTO : MAX_DATA);
    if (!body) return reply(413);
    if (photo) {
      if (ok === null) return reply(404);
      const r = await pool.query(
        `INSERT INTO foto (kasa, ad, veri)
         SELECT $1, $2, $3 WHERE (SELECT count(*) FROM foto WHERE kasa = $1 AND ad <> $2) < ${MAX_PHOTOS}
         ON CONFLICT (kasa, ad) DO UPDATE SET veri = excluded.veri`, [id, photo, body]);
      return reply(r.rowCount ? 204 : 507);
    }
    const version = Number(request.headers.get('x-surum'));
    if (!Number.isInteger(version) || version < 0) return reply(400);
    const r = ok === null
      ? await pool.query(
        `INSERT INTO kasa (id, yaz, surum, veri)
         SELECT $1, $2, 1, $3 WHERE (SELECT count(*) FROM kasa) < ${MAX_VAULTS}
         ON CONFLICT (id) DO NOTHING RETURNING surum`, [id, key, body])
      : await pool.query(
        `UPDATE kasa SET veri = $2, surum = surum + 1, guncellendi = now()
         WHERE id = $1 AND surum = $3 RETURNING surum`, [id, body, version]);
    if (!r.rowCount) return reply(ok === null ? 507 : 409);
    return reply(204, null, { 'X-Surum': String(r.rows[0].surum) });
  });
}

export function DELETE(request) {
  return handle(request, true, async (pool, id, key, photo) => {
    const ok = await allowed(pool, id, key);
    if (ok === null) return reply(404);
    if (!ok) return reply(403);
    if (photo) await pool.query('DELETE FROM foto WHERE kasa = $1 AND ad = $2', [id, photo]);
    else await pool.query('DELETE FROM kasa WHERE id = $1', [id]);
    return reply(204);
  });
}
