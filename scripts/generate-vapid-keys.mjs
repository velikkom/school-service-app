// VAPID anahtar çifti üretir (Web Push, Sprint 9). Çıktıyı .env'ye ekleyin; ASLA commit etmeyin.
// Kullanım: node scripts/generate-vapid-keys.mjs
import { generateKeyPairSync } from "node:crypto";

const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const pub = publicKey.export({ format: "jwk" });
const priv = privateKey.export({ format: "jwk" });
const b64 = (s) => Buffer.from(s, "base64url");
// Ham sıkıştırılmamış açık anahtar: 0x04 || X || Y (65 bayt), base64url
const raw = Buffer.concat([Buffer.from([4]), b64(pub.x), b64(pub.y)]).toString("base64url");
console.log(`VAPID_PUBLIC_KEY=${raw}`);
console.log(`VAPID_PRIVATE_KEY=${priv.d}`);
console.log("VAPID_SUBJECT=mailto:destek@ornek-firma.test");
