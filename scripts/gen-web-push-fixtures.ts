// Encrypts payloads with PPM's own Web Push encryptor (`src/services/web-push/web-push-crypto.ts`,
// imported read-only) for FcmWebPushKeysTest. Run from this repository, with a scratch PPM_HOME:
//
//   PPM_HOME=$(mktemp -d) bun scripts/gen-web-push-fixtures.ts ../ppm > app/src/test/resources/push/ts-web-push-fixtures.json
import { resolve } from "node:path";

const ppm = resolve(process.argv[2] ?? "../ppm");
const { encryptPushPayload, base64UrlEncode, MAX_PLAINTEXT_BYTES } = await import(`${ppm}/src/services/web-push/web-push-crypto.ts`);

const pair = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]) as CryptoKeyPair;
const p256dh = new Uint8Array(await crypto.subtle.exportKey("raw", pair.publicKey));
const jwk = await crypto.subtle.exportKey("jwk", pair.privateKey);
const auth = crypto.getRandomValues(new Uint8Array(16));
const enc = new TextEncoder();

const chat = JSON.stringify({ title: "Chat completed · Pixel 7", body: "ppm — Fix the FCM keys\nAll tests pass.", url: "https://ppm.example/project/ppm?openChat=abc", tag: "chat-abc", project: "ppm", sessionId: "abc", providerId: "claude", kind: "done" });
const vi = JSON.stringify({ title: "Cần duyệt", body: "ppm — Bash cần quyền 🔐 “rm -rf build”", url: "/project/ppm?openChat=x", kind: "question" });
// The largest plaintext the encryptor takes, so the body is exactly one 4096-byte record.
const base = { title: "Big", body: "", url: "/" };
const big = JSON.stringify({ ...base, body: "x".repeat(MAX_PLAINTEXT_BYTES - JSON.stringify(base).length) });
if (enc.encode(big).length !== MAX_PLAINTEXT_BYTES) throw new Error(`big is ${enc.encode(big).length} bytes`);

const cases = [];
for (const [name, text] of [["chat", chat], ["vietnamese", vi], ["max", big]] as const) {
  const body = await encryptPushPayload(enc.encode(text), p256dh, auth);
  cases.push({ name, plaintext: text, body: base64UrlEncode(body) });
}
console.log(JSON.stringify({ privateKey: jwk.d, p256dh: base64UrlEncode(p256dh), auth: base64UrlEncode(auth), cases }, null, 1));
