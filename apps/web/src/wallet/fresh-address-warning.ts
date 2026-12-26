// A002 residual, stated where fresh addresses are issued (payment
// creation and Receive rotation share this wording): the
// fresh-address counter is per-device, and the on-chain candidate
// probe can only see an address that was already paid or otherwise
// used. An address issued for a still-unpaid payment link looks
// unused, so the same recovery phrase on another device or browser
// can issue it again for a different link. Only a server or another
// shared counter closes that fully; without one, this warning is
// the control, so it names the unpaid case instead of implying
// fresh means unique everywhere. Kept in its own module so the
// screens render the real text even where the wallet context is
// mocked in tests.
export const FRESH_ADDRESS_DEVICE_WARNING =
  'Fresh-address counters live on this device only. Using the same ' +
  'recovery phrase on another device or browser can reissue an ' +
  'address that an unpaid payment link already uses, because an ' +
  'unpaid address looks unused on-chain. Create payment links and ' +
  'new receiving addresses from one device to keep each address ' +
  'unique.';
