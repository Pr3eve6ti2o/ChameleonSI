// Vault password policy — A-M4 (2026-12-31).
//
// The rejection list and shape checks live in the wallet layer
// so createVault/replaceVault/changePassword enforce them for
// every caller, not only the screens that remember to ask.
// The UI strength hint (ui/password-strength.ts) reads the same
// common-password set. Policy itself is unchanged and
// owner-set: a password is OPTIONAL (empty = no password, an
// acknowledged choice at create/import); a password that IS
// set must not be one attackers guess first. Existing vaults
// are untouched — this runs only while a password is chosen.

export const COMMON_PASSWORDS: ReadonlySet<string> = new Set([
  '12345678',
  '123456789',
  '1234567890',
  'password',
  'password1',
  'qwerty123',
  '11111111',
  '00000000',
  '87654321',
  'letmein1',
  // A-M4 (2026-12-31): the guessing-list head beyond the first
  // ten — dictionary words and names attackers try first, with
  // or without the trailing digit/symbol decoration stripped
  // in passwordRejectionReason below.
  'qwerty',
  'letmein',
  'admin',
  'welcome',
  'monkey',
  'dragon',
  'football',
  'baseball',
  'iloveyou',
  'sunshine',
  'princess',
  'superman',
  'batman',
  'trustno1',
  'starwars',
  'pokemon',
  'naruto',
  'lol12345',
  'abc12345',
  'abcd1234',
  '1q2w3e4r',
  'qazwsxedc',
  'zxcvbnm1',
  'asdfghjkl',
  'secret123',
  'changeme',
  'default1',
  'computer',
  'internet',
  'samsung1',
  'google123',
  'bitcoin1',
  'ethereum',
  'wallet123',
  'crypto123',
  'freedom1',
  'whatever',
  'killer123',
  'charlie1',
  'thomas123',
  'jordan123',
  'michael1',
  'hunter123',
  'buster123',
  'soccer123',
  'hockey123',
  'george123',
  'andrew123',
  'joshua123',
  'matthew1',
  'robert123',
  'daniel123',
  'jessica1',
  'pepper123',
  '1111111111',
  '123123123',
  '1122334455',
  '1212121212',
  '123321123',
  '7777777777',
  '8888888888',
  '9999999999',
  '0000000000',
  '1357924680',
  '1020304050',
]);

/**
 * A009: passwords that are refused when a NEW vault password is set.
 * Common, repeated and sequential passwords are guessed first, so
 * they are rejected outright rather than hinted at. Existing vaults
 * are untouched — this runs only while a password is being chosen.
 * Returns the refusal reason, or null when the password may be set.
 */
export function passwordRejectionReason(password: string): string | null {
  if (password.length === 0) return null;
  const lower = password.toLowerCase();
  // A-M4: normalise the decorations guessing lists apply —
  // leetspeak substitutions and a trailing digit/symbol run —
  // so "P@ssw0rd!" and "monkey2024" match their base words.
  const unleet = lower
    .replace(/[@4]/g, 'a')
    .replace(/0/g, 'o')
    .replace(/[1!|]/g, 'i')
    .replace(/3/g, 'e')
    .replace(/[$5]/g, 's')
    .replace(/7/g, 't');
  const base = unleet.replace(/[^a-z]+$/, '');
  const strippedBase = lower
    .replace(/[^a-z0-9]+$/, '')
    .replace(/\d+$/, '')
    .replace(/[@4]/g, 'a')
    .replace(/0/g, 'o')
    .replace(/[1|]/g, 'i')
    .replace(/3/g, 'e')
    .replace(/[$5]/g, 's')
    .replace(/7/g, 't')
    .replace(/[^a-z]+$/, '');
  if (
    COMMON_PASSWORDS.has(lower) ||
    COMMON_PASSWORDS.has(unleet) ||
    (base.length >= 4 && COMMON_PASSWORDS.has(base)) ||
    (strippedBase.length >= 4 && COMMON_PASSWORDS.has(strippedBase))
  ) {
    return 'That password is on every guessing list. Choose a longer, less predictable one.';
  }
  if (/^(.)\1+$/.test(password)) {
    return 'A repeated character is guessed first. Choose a longer, less predictable password.';
  }
  // A-M4: a short pattern repeated to length ("abcabcabc",
  // "12121212", "qweqweqwe") has the entropy of the pattern.
  for (let size = 2; size <= 4; size += 1) {
    if (
      password.length >= size * 3 &&
      password ===
        password.slice(0, size).repeat(Math.ceil(password.length / size)).slice(0, password.length)
    ) {
      return 'A repeated pattern is guessed first. Choose a longer, less predictable password.';
    }
  }
  if (
    '0123456789abcdefghijklmnopqrstuvwxyz'.includes(lower) ||
    '9876543210zyxwvutsrqponmlkjihgfedcba'.includes(lower)
  ) {
    return 'A straight sequence is guessed first. Choose a longer, less predictable password.';
  }
  // A-M4: keyboard walks along a row, either direction.
  const rows = [
    '1234567890',
    'qwertyuiop',
    'asdfghjkl',
    'zxcvbnm',
    '1qaz2wsx',
    'qazwsxedcrfvtgb',
  ];
  if (
    rows.some(
      (row) =>
        row.includes(lower) ||
        [...row].reverse().join('').includes(lower) ||
        (strippedBase.length >= 6 && row.includes(strippedBase)),
    ) &&
    lower.length >= 6
  ) {
    return 'A keyboard walk is guessed first. Choose a longer, less predictable password.';
  }
  // A-M4: a purely numeric password under 12 digits is a
  // date or a PIN stretched — guessed by enumeration.
  if (/^\d+$/.test(password) && password.length < 12) {
    return 'A short number-only password is guessed first. Choose a longer, less predictable password.';
  }
  return null;
}
