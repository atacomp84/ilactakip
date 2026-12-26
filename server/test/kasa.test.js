// DATABASE_URL boş bir deneme veritabanını göstermelidir.
import { test, after } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes, randomUUID } from 'node:crypto';
import { GET, PUT, DELETE } from '../api/kasa.js';

const hex = () => randomBytes(32).toString('hex');
const call = (fn, id, { key, body, version, photo } = {}) => fn(new Request(
  'http://x/api/kasa' + (photo ? `?foto=${photo}` : ''), {
    method: fn.name, body,
    headers: { 'x-kasa': id, ...(key && { 'x-yaz': key }), ...(version !== undefined && { 'x-surum': String(version) }) },
  }));
const text = async (r) => Buffer.from(await r.arrayBuffer()).toString();
after(() => setTimeout(() => process.exit(), 100).unref());

test('yazar, okur, sürüm çakışmasını yakalar', async () => {
  const id = hex(), key = hex();
  assert.equal((await call(GET, id)).status, 404);
  assert.equal((await call(PUT, id, { key, body: 'bir', version: 0 })).headers.get('x-surum'), '1');
  assert.equal((await call(PUT, id, { key, body: 'iki', version: 1 })).headers.get('x-surum'), '2');
  assert.equal((await call(PUT, id, { key, body: 'eski', version: 1 })).status, 409);
  assert.equal(await text(await call(GET, id)), 'iki');
});

test('yazma anahtarı olmayan değiştiremez ve silemez', async () => {
  const id = hex(), key = hex();
  await call(PUT, id, { key, body: 'bir', version: 0 });
  assert.equal((await call(PUT, id, { body: 'x', version: 1 })).status, 401);
  assert.equal((await call(PUT, id, { key: hex(), body: 'x', version: 1 })).status, 403);
  assert.equal((await call(DELETE, id, { key: hex() })).status, 403);
  assert.equal((await call(PUT, id, { key: hex(), body: 'x', photo: randomUUID() })).status, 403);
  assert.equal(await text(await call(GET, id)), 'bir');
});

test('hatalı kimlik ve büyük veri reddedilir', async () => {
  assert.equal((await call(GET, "' OR 1=1")).status, 401);
  assert.equal((await call(PUT, hex(), { key: hex(), body: Buffer.alloc(300 * 1024, 1), version: 0 })).status, 413);
});

test('fotoğraf saklanır ve kasa silinince silinir', async () => {
  const id = hex(), key = hex(), photo = randomUUID();
  assert.equal((await call(PUT, id, { key, body: 'f', photo })).status, 404);
  await call(PUT, id, { key, body: 'bir', version: 0 });
  assert.equal((await call(PUT, id, { key, body: 'resim', photo })).status, 204);
  assert.equal(await text(await call(GET, id, { photo })), 'resim');
  assert.equal((await call(GET, hex(), { photo })).status, 404);
  assert.equal((await call(DELETE, id, { key })).status, 204);
  assert.equal((await call(GET, id, { photo })).status, 404);
  assert.equal((await call(GET, id)).status, 404);
});
