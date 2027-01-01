#!/usr/bin/env node
// Enrolment helper: turn a chk_ key into the hash the server stores.
//
// The key is read from stdin, never argv (argv is visible to other
// processes) and never echoed. Only the hash is printed; put that
// hash in CHAMELEONKIT_API_KEY_HASHES. The key itself stays with the
// merchant, and the seed phrase is never involved.
//
//   printf '%s' "$CHK_KEY" | node src/hash-key.mjs
//   CHAMELEONKIT_API_KEY_PEPPER=... printf '%s' "$CHK_KEY" | node src/hash-key.mjs
//
// (Prefer a prompt/secret manager over a shell variable in real use;
// the variable form is shown only to name the input channel.)
import { hashApiKey } from './verify.mjs';

const chunks = [];
for await (const chunk of process.stdin) chunks.push(chunk);
const apiKey = Buffer.concat(chunks).toString('utf8').trim();
const pepper =
  process.env.CHAMELEONKIT_API_KEY_PEPPER ??
  process.env.CHAMELEONKIT_API_KEY_PEPPER ??
  '';
if (pepper !== '' && pepper.length < 16) {
  console.error('hash-key: CHAMELEONKIT_API_KEY_PEPPER must be at least 16 characters.');
  process.exit(1);
}
try {
  console.log(hashApiKey(apiKey, pepper));
} catch (error) {
  console.error(`hash-key: ${error.message}`);
  process.exit(1);
}
