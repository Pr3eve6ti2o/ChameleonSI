// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createRoot } from 'react-dom/client';
import { act } from 'react-dom/test-utils';
import {
  FRESH_ADDRESS_DEVICE_WARNING,
  RECEIVE_INDEX_KEY,
  REFRESH_CONCURRENCY_LIMIT,
  WalletProvider,
  createRefreshLimiter,
  mergeReceiveIndices,
  nextReceiveIndex,
  readReceiveIndices,
  receiveIndicesStorageCorrupt,
  resetReceiveIndices,
  rollbackReceiveIndices,
  useWallet,
  writeReceiveIndices,
} from './wallet-context';
import { getAdapter } from '../wallet/adapters';
import {
  fetchTokenBalance,
  fetchTokenBalances,
} from '../wallet/adapters/token-balances';
import { deriveAddressesAt } from '../wallet/core';
import { DEFAULT_TOKENS, tokenKeyOf } from '../wallet/tokens';
import { createVault, deleteVault } from '../wallet/vault';
import { setPassphraseUsed } from '../wallet/passphrase';
import { BTC_PROFILE_ID, EVM_PROFILE_ID } from './test-helpers';
import { ISSUED_ADDRESS_REGISTRY_KEY } from '../wallet/issued-address-registry';

// Auto-lock tests are restored for the optional auto-lock order.
// The redesigned timer has no persisted deadline: the full duration is always
// counted from the last unlock or activity.
// The passphrase tests below pass the passphrase to createVault — the session
// passphrase is set at creation — and derivation runs through refreshVaultAccounts.

vi.mock('../wallet/adapters/token-balances', () => ({
  // A non-zero mainnet balance: if devnet mode ever calls this, the
  // leak is visible as an 'available' token balance.
  fetchTokenBalance: vi.fn(async () => ({
    status: 'ok',
    data: {
      chain: 'eth',
      address: '0x0000000000000000000000000000000000000000',
      networkId: 'eip155:1',
      valueBaseUnits: '123000000',
      decimals: 6,
      source: 'mock',
      fetchedAt: Date.now(),
    },
    source: 'mock',
    fetchedAt: Date.now(),
  })),
  // BR-05: probe token leg; default throws like the old missing
  // export so refresh behaviour is unchanged unless a test opts in.
  fetchTokenBalances: vi.fn(async () => {
    throw new Error('token batch not stubbed');
  }),
}));

vi.mock('../wallet/adapters', () => ({
  getAdapter: vi.fn(() => undefined),
  getDevnetAdapter: vi.fn(() => undefined),
  getAdapterForMode: vi.fn(() => undefined),
  registerAdapter: vi.fn(),
  registerDevnetAdapter: vi.fn(),
  registeredChains: vi.fn(() => []),
  registeredDevnetChains: vi.fn(() => []),
  registerAllAdapters: vi.fn(),
  registerDevnetAdapters: vi.fn(),
}));

const testGlobal = globalThis as typeof globalThis & {
  IS_REACT_ACT_ENVIRONMENT?: boolean;
};

// Published wallet-core TREZOR BIP-39 vector (public test data, test-only):
// passphrase "TREZOR" derives ETH 0x27Ef5cDBe01777D62438AfFeb695e33fC2335979.
const VECTOR_MNEMONIC =
  'ripple scissors kick mammal hire column oak again sun offer wealth tomorrow wagon turn fatal';
const VECTOR_ETH = '0x27Ef5cDBe01777D62438AfFeb695e33fC2335979';
const TEST_PASSWORD = 'vault-test-password-2026';
const TEST_PROFILES = [EVM_PROFILE_ID, BTC_PROFILE_ID];

let exposed: ReturnType<typeof useWallet> | undefined;

function Probe() {
  exposed = useWallet();
  return null;
}

async function mountProvider() {
  const div = document.createElement('div');
  document.body.appendChild(div);
  const root = createRoot(div);
  const previousActEnvironment = testGlobal.IS_REACT_ACT_ENVIRONMENT;
  testGlobal.IS_REACT_ACT_ENVIRONMENT = true;
  await act(async () => {
    root.render(
      <WalletProvider>
        <Probe />
      </WalletProvider>,
    );
  });
  return {
    cleanup: async () => {
      try {
        await act(async () => {
          root.unmount();
        });
      } finally {
        div.remove();
        if (previousActEnvironment === undefined) {
          delete testGlobal.IS_REACT_ACT_ENVIRONMENT;
        } else {
          testGlobal.IS_REACT_ACT_ENVIRONMENT = previousActEnvironment;
        }
      }
    },
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  localStorage.clear();
  deleteVault();
  setPassphraseUsed(false);
  exposed = undefined;
});

describe('wallet context — passphrase', () => {
  it('does not derive addresses without the session passphrase when the flag is set', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES);
    // No passphrase was given at creation, so the session passphrase is
    // unknown; the flag only records that one was used. Deriving with ''
    // would produce (and persist) the wrong addresses, so no derivation
    // happens at all.
    setPassphraseUsed(true);
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      expect(exposed!.vaultState).toBe('unlocked');
      expect(exposed!.vaultAddresses.eth).toEqual([]);
    } finally {
      await mounted.cleanup();
    }
  });

  it('derives with the passphrase when it is given at creation', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    setPassphraseUsed(true);
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      expect(exposed!.vaultState).toBe('unlocked');
      expect(exposed!.vaultAddresses.eth[0]).toBe(VECTOR_ETH);
    } finally {
      await mounted.cleanup();
    }
  });

  it('derives different addresses with a wrong passphrase', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'WRONG');
    setPassphraseUsed(true);
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      expect(exposed!.vaultState).toBe('unlocked');
      expect(exposed!.vaultAddresses.eth[0]).not.toBe(VECTOR_ETH);
    } finally {
      await mounted.cleanup();
    }
  });
});

describe('wallet context — selected chain default (Deep Audit 2 follow-up, B-F3)', () => {
  it('defaults the selected chain to Ethereum, the fresh wallet headline', async () => {
    // B-F3: a fresh wallet's headline address is Ethereum. The 'btc'
    // default defeated the B-F3 Ethereum rule in Send (Send prefers
    // the context selection when the wallet has that chain), so a
    // fresh vault opened Send — and Receive's token step — on Bitcoin.
    const mounted = await mountProvider();
    try {
      expect(exposed!.selectedChain).toBe('eth');
    } finally {
      await mounted.cleanup();
    }
  });
});

describe('wallet context — vault account selection', () => {
  it('derives the selected account/index on setVaultAccount', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        // The vector mnemonic only derives VECTOR_ETH with passphrase TREZOR.
        await exposed!.refreshVaultAccounts();
      });
      expect(exposed!.vaultAccount).toEqual({ account: 0, index: 0 });
      expect(exposed!.vaultAddresses.eth[0]).toBe(VECTOR_ETH);
      const tonBefore = exposed!.vaultAddresses.ton[0];
      await act(async () => {
        await exposed!.setVaultAccount(0, 1);
      });
      expect(exposed!.vaultAccount).toEqual({ account: 0, index: 1 });
      const expected = await deriveAddressesAt(
        VECTOR_MNEMONIC,
        'TREZOR',
        0,
        1,
      );
      expect(exposed!.vaultAddresses.eth[0]).toBe(expected.eth);
      expect(exposed!.vaultAddresses.btc[0]).toBe(expected.btc);
      expect(exposed!.vaultAddresses.trx[0]).toBe(expected.trx);
      // Lane A: TON rotates with the index too.
      expect(exposed!.vaultAddresses.ton[0]).toBe(expected.ton);
      expect(exposed!.vaultAddresses.ton[0]).not.toBe(tonBefore);
    } finally {
      await mounted.cleanup();
    }
  });

  it('rejects out-of-range account/index without changing the selection', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      await expect(
        act(async () => {
          await exposed!.setVaultAccount(0, 0x80000000);
        }),
      ).rejects.toThrow(RangeError);
      expect(exposed!.vaultAccount).toEqual({ account: 0, index: 0 });
      expect(exposed!.vaultAddresses.eth[0]).toBe(VECTOR_ETH);
    } finally {
      await mounted.cleanup();
    }
  });
});

describe('wallet context — balance before history (Lane B)', () => {
  // Recording adapters: balance takes 50ms, so a parallel history call
  // would observably start before the balance settles. The vault-accounts
  // refresh path must start history only after balances settle, so the
  // TON balance does not race the TON history for TonCenter's ~1 req/s token.
  const calls: string[] = [];
  const recordingAdapter = (chain: string) => ({
    chain,
    networkId: `test:${chain}`,
    getBalance: async () => {
      calls.push(`balance-start:${chain}`);
      await new Promise((resolve) => {
        setTimeout(resolve, 50);
      });
      calls.push(`balance-end:${chain}`);
      return {
        status: 'ok' as const,
        data: {
          chain,
          address: 'test-address',
          networkId: `test:${chain}`,
          valueBaseUnits: '0',
          decimals: 9,
          source: 'test',
          fetchedAt: 0,
        },
        source: 'test',
        fetchedAt: 0,
      };
    },
    getHistory: async () => {
      calls.push(`history-start:${chain}`);
      return { status: 'ok' as const, data: [], source: 'test', fetchedAt: 0 };
    },
    estimateFee: async () => ({ status: 'unavailable' as const, reason: 'test' }),
    getTxInputs: async () => ({ status: 'unavailable' as const, reason: 'test' }),
    broadcast: async () => {
      throw new Error('disabled');
    },
  });

  it('starts history only after balances settle on vault accounts refresh', async () => {
    calls.length = 0;
    vi.mocked(getAdapter).mockImplementation(
      ((chain: string) => recordingAdapter(chain)) as unknown as typeof getAdapter,
    );
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      // Balances/history load in the background after the refresh.
      await act(async () => {
        for (let i = 0; i < 100; i += 1) {
          if (
            calls.includes('balance-end:ton') &&
            calls.includes('history-start:ton')
          ) {
            break;
          }
          await new Promise((resolve) => {
            setTimeout(resolve, 100);
          });
        }
      });
      expect(calls).toContain('balance-end:ton');
      expect(calls).toContain('history-start:ton');
      expect(calls.indexOf('balance-end:ton')).toBeLessThan(
        calls.indexOf('history-start:ton'),
      );
    } finally {
      await mounted.cleanup();
    }
  });
});

describe('wallet context — balance source (Lane F, FIX-ALL)', () => {
  // The Networks screen shows which host answered the last balance
  // ("Last balance from …"), so refreshBalances must keep the
  // adapter's answering source on the balance state — not just the
  // value. The adapter below answers from a named host.
  it('records the answering host on the balance state', async () => {
    const adapter = (chain: string) => ({
      chain,
      networkId: `test:${chain}`,
      getBalance: async () => ({
        status: 'ok' as const,
        data: {
          chain,
          address: 'test-address',
          networkId: `test:${chain}`,
          valueBaseUnits: '0',
          decimals: 18,
          source: '1rpc.io',
          fetchedAt: 0,
        },
        source: '1rpc.io',
        fetchedAt: 0,
      }),
      getHistory: async () => ({
        status: 'ok' as const,
        data: [],
        source: '1rpc.io',
        fetchedAt: 0,
      }),
      estimateFee: async () => ({ status: 'unavailable' as const, reason: 'test' }),
      getTxInputs: async () => ({ status: 'unavailable' as const, reason: 'test' }),
      broadcast: async () => {
        throw new Error('disabled');
      },
    });
    vi.mocked(getAdapter).mockImplementation(
      ((chain: string) => adapter(chain)) as unknown as typeof getAdapter,
    );
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      // refreshVaultAccounts refreshes balances in the background;
      // wait for the ETH balance to settle before asserting.
      await act(async () => {
        for (let i = 0; i < 100; i += 1) {
          if (exposed?.balances.eth.status === 'zero') break;
          await new Promise((resolve) => {
            setTimeout(resolve, 100);
          });
        }
      });
      expect(exposed?.balances.eth.status).toBe('zero');
      expect(exposed?.balances.eth.source).toBe('1rpc.io');
    } finally {
      await mounted.cleanup();
    }
  });
});

describe('wallet context — balances stamp honesty (Lane E, G9)', () => {
  it('advances the Balances updated stamp only when a balance lands fresh', async () => {
    // Lane E (G9): a balance pass where every fetch fails must keep
    // the last real "Balances updated" time instead of stamping the
    // failed settle as an update.
    let mode: 'ok' | 'fail' = 'ok';
    const adapter = (chain: string) => ({
      chain,
      networkId: `test:${chain}`,
      getBalance: async () =>
        mode === 'ok'
          ? {
              status: 'ok' as const,
              data: {
                chain,
                address: 'test-address',
                networkId: `test:${chain}`,
                valueBaseUnits: '0',
                decimals: 18,
                source: '1rpc.io',
                fetchedAt: 0,
              },
              source: '1rpc.io',
              fetchedAt: 0,
            }
          : { status: 'unavailable' as const, reason: 'unsupported' },
      getHistory: async () => ({
        status: 'ok' as const,
        data: [],
        source: '1rpc.io',
        fetchedAt: 0,
      }),
      estimateFee: async () => ({ status: 'unavailable' as const, reason: 'test' }),
      getTxInputs: async () => ({ status: 'unavailable' as const, reason: 'test' }),
      broadcast: async () => {
        throw new Error('disabled');
      },
    });
    vi.mocked(getAdapter).mockImplementation(
      ((chain: string) => adapter(chain)) as unknown as typeof getAdapter,
    );
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      await act(async () => {
        for (let i = 0; i < 100; i += 1) {
          if (exposed?.balances.eth.status === 'zero') break;
          await new Promise((resolve) => {
            setTimeout(resolve, 100);
          });
        }
      });
      expect(exposed?.balances.eth.status).toBe('zero');
      const stampAfterGood = exposed?.balancesUpdatedAtMs;
      expect(typeof stampAfterGood).toBe('number');

      // A minute later every balance fetch fails: the stamp must
      // not advance to the failed settle.
      mode = 'fail';
      const later = (stampAfterGood as number) + 60_000;
      vi.spyOn(Date, 'now').mockReturnValue(later);
      try {
        await act(async () => {
          await exposed!.refreshBalances({ force: true });
        });
      } finally {
        vi.restoreAllMocks();
      }
      expect(exposed?.balancesUpdatedAtMs).toBe(stampAfterGood);
    } finally {
      await mounted.cleanup();
    }
  });
});

describe('wallet context — refresh concurrency cap (marketing fix, Lane 1)', () => {
  // The 44-row dashboard used to fire every balance/history/token read
  // at once (~50 requests in the first second); the free tiers 429 and
  // the hero read "$0.00 (Partial)". One shared limiter caps all
  // refresh network calls at REFRESH_CONCURRENCY_LIMIT.
  it('caps createRefreshLimiter at the configured limit', async () => {
    expect(REFRESH_CONCURRENCY_LIMIT).toBe(4);
    const limiter = createRefreshLimiter(REFRESH_CONCURRENCY_LIMIT);
    let inFlight = 0;
    let maxInFlight = 0;
    const task = async () => {
      inFlight += 1;
      maxInFlight = Math.max(maxInFlight, inFlight);
      await new Promise((resolve) => {
        setTimeout(resolve, 20);
      });
      inFlight -= 1;
      return 'done';
    };
    const results = await Promise.all(
      Array.from({ length: 10 }, () => limiter.run(task)),
    );
    expect(results).toEqual(Array(10).fill('done'));
    expect(maxInFlight).toBe(REFRESH_CONCURRENCY_LIMIT);
  });

  it('propagates a task rejection through the limiter and keeps serving', async () => {
    const limiter = createRefreshLimiter(2);
    await expect(
      limiter.run(async () => {
        throw new Error('boom');
      }),
    ).rejects.toThrow('boom');
    await expect(limiter.run(async () => 'ok')).resolves.toBe('ok');
  });

  it('releases the slot when a task throws synchronously (1C-F07)', async () => {
    const limiter = createRefreshLimiter(1);
    await expect(
      limiter.run<string>(() => {
        throw new Error('sync boom');
      }),
    ).rejects.toThrow('sync boom');
    // The slot must be free again: with limit 1, a leaked slot would
    // queue this task forever and the await would time out.
    await expect(limiter.run(async () => 'ok')).resolves.toBe('ok');
  });

  // 20 s budget: the 3 s settle wait below plus vault creation and
  // two refreshes exceed the 5 s default under CI load, and the
  // timeout cascades into later suites through shared setup
  // (run 48856375055). Assertions unchanged.
  it('never runs more than the limit of balance reads at once', async () => {
    let inFlight = 0;
    let maxInFlight = 0;
    let calls = 0;
    vi.mocked(getAdapter).mockImplementation(
      ((chain: string) => ({
        chain,
        networkId: `test:${chain}`,
        getBalance: async () => {
          calls += 1;
          inFlight += 1;
          maxInFlight = Math.max(maxInFlight, inFlight);
          await new Promise((resolve) => {
            setTimeout(resolve, 50);
          });
          inFlight -= 1;
          return {
            status: 'ok' as const,
            data: {
              chain,
              address: 'test-address',
              networkId: `test:${chain}`,
              valueBaseUnits: '0',
              decimals: 9,
              source: 'test',
              fetchedAt: 0,
            },
            source: 'test',
            fetchedAt: 0,
          };
        },
        getHistory: async () => ({
          status: 'ok' as const,
          data: [],
          source: 'test',
          fetchedAt: 0,
        }),
        estimateFee: async () => ({
          status: 'unavailable' as const,
          reason: 'test',
        }),
        getTxInputs: async () => ({
          status: 'unavailable' as const,
          reason: 'test',
        }),
        broadcast: async () => {
          throw new Error('disabled');
        },
      })) as unknown as typeof getAdapter,
    );
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      // Let the background balances/history refresh settle.
      await act(async () => {
        await new Promise((resolve) => {
          setTimeout(resolve, 3000);
        });
      });
      inFlight = 0;
      maxInFlight = 0;
      calls = 0;
      await act(async () => {
        // Phase 7 (7B-3): forced — a plain refresh would correctly
        // skip the fresh background pass, so no reads would run and
        // there would be nothing to measure the limiter against.
        await exposed!.refreshBalances({ force: true });
      });
      // All 22 balance-verified chains read (more than one limiter
      // window), yet no more than the limit ever ran at once.
      expect(calls).toBeGreaterThan(REFRESH_CONCURRENCY_LIMIT);
      expect(maxInFlight).toBeLessThanOrEqual(REFRESH_CONCURRENCY_LIMIT);
      expect(maxInFlight).toBeGreaterThan(1);
    } finally {
      await mounted.cleanup();
    }
  }, 20_000);
});

describe('wallet context — optional auto-lock', () => {
  let cleanup: Awaited<ReturnType<typeof mountProvider>>['cleanup'] | undefined;

  beforeEach(async () => {
    vi.useFakeTimers();

    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES);

    const mounted = await mountProvider();
    cleanup = mounted.cleanup;
    await act(async () => {
      await exposed!.refreshVaultAccounts();
    });
  });

  afterEach(async () => {
    await cleanup?.();
    cleanup = undefined;
    vi.useRealTimers();
  });

  it('defaults to off and preserves the unlocked vault for 10 minutes', async () => {
    expect(exposed!.autoLockEnabled).toBe(false);

    await act(async () => {
      vi.advanceTimersByTime(10 * 60_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
    // Password-only: no derived key is ever stored, with auto-lock off
    // or on — the vault stays open in memory only.
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('enabling auto-lock leaves the vault open in memory and stores no key', async () => {
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();

    await act(async () => {
      await exposed!.setAutoLockEnabled(true);
    });

    expect(exposed!.autoLockEnabled).toBe(true);
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
  });

  it('locks at one minute and clears vault addresses and balance availability', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(1);
      await exposed!.setAutoLockEnabled(true);
    });

    await act(async () => {
      vi.advanceTimersByTime(59_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');

    await act(async () => {
      vi.advanceTimersByTime(1_000);
    });

    expect(exposed!.vaultState).toBe('locked');
    expect(Object.values(exposed!.vaultAddresses).every((addresses) => addresses.length === 0)).toBe(true);
    expect(exposed!.balances.eth.status).toBe('unavailable');
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('resets the timer on pointerdown activity', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(1);
      await exposed!.setAutoLockEnabled(true);
    });

    await act(async () => {
      vi.advanceTimersByTime(59_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');

    await act(async () => {
      window.dispatchEvent(new Event('pointerdown'));
    });

    await act(async () => {
      vi.advanceTimersByTime(59_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');

    await act(async () => {
      vi.advanceTimersByTime(1_000);
    });

    expect(exposed!.vaultState).toBe('locked');
  });

  it('stores no key and cancels the timer when disabled while unlocked', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(1);
      await exposed!.setAutoLockEnabled(true);
    });

    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();

    await act(async () => {
      vi.advanceTimersByTime(59_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');

    await act(async () => {
      await exposed!.setAutoLockEnabled(false);
    });

    expect(exposed!.autoLockEnabled).toBe(false);
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();

    await act(async () => {
      vi.advanceTimersByTime(10 * 60_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('disabling while locked just flips the preference; unlocking stores no key', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(1);
      await exposed!.setAutoLockEnabled(true);
    });

    await act(async () => {
      vi.advanceTimersByTime(60_000);
    });

    expect(exposed!.vaultState).toBe('locked');
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();

    // Disabling auto-lock while locked needs no password step any more:
    // toggling is a preference flip only, and the vault stays locked.
    await act(async () => {
      await exposed!.setAutoLockEnabled(false);
    });

    expect(exposed!.autoLockEnabled).toBe(false);
    expect(exposed!.vaultState).toBe('locked');
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();

    await act(async () => {
      await exposed!.unlockVault(TEST_PASSWORD);
    });

    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('locks on pagehide when Immediately (0 minutes) is enabled', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(0);
      await exposed!.setAutoLockEnabled(true);
    });

    expect(exposed!.autoLockMinutes).toBe(0);
    expect(exposed!.vaultState).toBe('unlocked');

    await act(async () => {
      window.dispatchEvent(new Event('pagehide'));
    });

    expect(exposed!.vaultState).toBe('locked');
    expect(Object.values(exposed!.vaultAddresses).every((addresses) => addresses.length === 0)).toBe(true);
    expect(exposed!.balances.eth.status).toBe('unavailable');
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('locks and unlocks a password vault through the context', async () => {
    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultHasPassword).toBe(true);

    await act(async () => {
      exposed!.lockVault();
    });
    expect(exposed!.vaultState).toBe('locked');
    expect(
      Object.values(exposed!.vaultAddresses).every(
        (addresses) => addresses.length === 0,
      ),
    ).toBe(true);

    await act(async () => {
      await exposed!.unlockVault(TEST_PASSWORD);
    });
    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
  });

  it('removes a leftover stored key on mount (upgrade migration)', async () => {
    // A pre-change install left the raw key behind. The mount effect
    // deletes it; nothing ever reads it.
    localStorage.setItem('chameleonkit-vault-key', 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=');
    expect(localStorage.getItem('chameleonkit-vault-key')).not.toBeNull();

    await cleanup!();
    cleanup = undefined;
    const remounted = await mountProvider();
    cleanup = remounted.cleanup;

    expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
    expect(exposed!.vaultState).toBe('unlocked');
  });

  it('reads the stored minutes preference after remounting', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(15);
    });

    expect(exposed!.autoLockMinutes).toBe(15);

    await cleanup!();
    cleanup = undefined;

    const remounted = await mountProvider();
    cleanup = remounted.cleanup;
    await act(async () => {
      await exposed!.refreshVaultAccounts();
    });

    expect(exposed!.autoLockMinutes).toBe(15);
  });
});
describe('wallet context — auto-lock real-time timer', () => {
  it(
    'locks after about one real minute of inactivity and stores no key',
    async () => {
      vi.useRealTimers();

      await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES);
      const mounted = await mountProvider();

      try {
        await act(async () => {
          await exposed!.refreshVaultAccounts();
        });
        expect(exposed!.vaultState).toBe('unlocked');

        const startedAt = Date.now();
        await act(async () => {
          await exposed!.setAutoLockMinutes(1);
          await exposed!.setAutoLockEnabled(true);
        });

        const deadline = Date.now() + 70_000;
        while (exposed!.vaultState !== 'locked' && Date.now() < deadline) {
          await act(async () => {
            await new Promise<void>((resolve) => setTimeout(resolve, 1_000));
          });
        }

        expect(exposed!.vaultState).toBe('locked');
        // Allow one second of timing tolerance, but reject premature locking.
        expect(Date.now() - startedAt).toBeGreaterThanOrEqual(59_000);
        expect(localStorage.getItem('chameleonkit-vault-key')).toBeNull();
      } finally {
        await mounted.cleanup();
      }
    },
    120_000,
  );
});

describe('wallet context — auto-lock deadline on return (iter69)', () => {
  it('locks at once when the tab returns after the deadline, even if the timer was throttled', async () => {
    vi.useFakeTimers();
    try {
      await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES);
      const mounted = await mountProvider();
      try {
        await act(async () => {
          await exposed!.refreshVaultAccounts();
        });
        expect(exposed!.vaultState).toBe('unlocked');
        await act(async () => {
          exposed!.setAutoLockMinutes(1);
          await exposed!.setAutoLockEnabled(true);
        });
        // Hidden-tab throttling / device sleep: wall-clock time
        // passes without the timer firing.
        vi.setSystemTime(Date.now() + 61_000);
        expect(exposed!.vaultState).toBe('unlocked');
        await act(async () => {
          window.dispatchEvent(new Event('focus'));
        });
        expect(exposed!.vaultState).toBe('locked');
      } finally {
        await mounted.cleanup();
      }
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('wallet context — passwordless vault', () => {
  let cleanup: Awaited<ReturnType<typeof mountProvider>>['cleanup'] | undefined;

  beforeEach(async () => {
    vi.useFakeTimers();

    await createVault(VECTOR_MNEMONIC, '', TEST_PROFILES);

    const mounted = await mountProvider();
    cleanup = mounted.cleanup;
    await act(async () => {
      await exposed!.refreshVaultAccounts();
    });
  });

  afterEach(async () => {
    await cleanup?.();
    cleanup = undefined;
    vi.useRealTimers();
  });

  it('reports no password and stays unlocked', async () => {
    expect(exposed!.vaultHasPassword).toBe(false);
    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
  });

  it('never locks: the auto-lock timer stays inert with no password', async () => {
    await act(async () => {
      exposed!.setAutoLockMinutes(1);
      await exposed!.setAutoLockEnabled(true);
    });
    expect(exposed!.autoLockEnabled).toBe(true);

    await act(async () => {
      vi.advanceTimersByTime(10 * 60_000);
    });

    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);

    await act(async () => {
      window.dispatchEvent(new Event('pagehide'));
    });
    expect(exposed!.vaultState).toBe('unlocked');
  });

  it('opens with the empty password through unlockVault', async () => {
    await act(async () => {
      exposed!.lockVault();
    });
    // A manual lock still drops the in-memory key; with no password the
    // vault reopens with no prompt.
    expect(exposed!.vaultState).toBe('locked');
    await act(async () => {
      await exposed!.unlockVault('');
    });
    expect(exposed!.vaultState).toBe('unlocked');
    expect(exposed!.vaultAddresses.eth.length).toBeGreaterThan(0);
  });
});

describe('wallet context — temporary devnet mode', () => {
  it('derives devnet addresses under a separate key and restores mainnet on toggle off', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      expect(exposed!.devnetEnabled).toBe(false);
      expect(exposed!.vaultAddresses.btc[0]).toMatch(/^bc1q/);
      const mainnetStored = localStorage.getItem('chameleonkit-vault-addresses:v1');
      expect(mainnetStored).toContain('bc1q');
      expect(localStorage.getItem('chameleonkit-vault-addresses-devnet:v1')).toBeNull();

      await act(async () => {
        await exposed!.setDevnetEnabled(true);
      });
      expect(exposed!.devnetEnabled).toBe(true);
      expect(localStorage.getItem('chameleonkit-devnet-enabled')).toBe('1');
      expect(exposed!.vaultAddresses.btc[0]).toMatch(/^tb1q/);
      expect(exposed!.vaultAddresses.ton[0]).toMatch(/^0Q/);
      expect(exposed!.vaultAddresses.eth[0]).toBe(VECTOR_ETH);
      const devnetStored = localStorage.getItem(
        'chameleonkit-vault-addresses-devnet:v1',
      );
      expect(devnetStored).toContain('tb1q');
      // The mainnet record is untouched by the devnet derivation.
      expect(localStorage.getItem('chameleonkit-vault-addresses:v1')).toBe(
        mainnetStored,
      );

      await act(async () => {
        await exposed!.setDevnetEnabled(false);
      });
      expect(exposed!.devnetEnabled).toBe(false);
      expect(localStorage.getItem('chameleonkit-devnet-enabled')).toBe('0');
      expect(exposed!.vaultAddresses.btc[0]).toMatch(/^bc1q/);
      expect(exposed!.vaultAddresses.ton[0]).toMatch(/^UQ/);
    } finally {
      await mounted.cleanup();
    }
  });

  it('never reads mainnet token balances in devnet mode', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      await act(async () => {
        await exposed!.setDevnetEnabled(true);
      });
      expect(exposed!.devnetEnabled).toBe(true);
      // The devnet ETH address IS the mainnet address (same m/44'/60'
      // path), so a mainnet ERC-20 read here would return the user's
      // real mainnet token balance inside devnet mode — the leak.
      expect(exposed!.vaultAddresses.eth[0]).toBe(VECTOR_ETH);
      // Let any in-flight auto-refresh settle before clearing the spy.
      await act(async () => {
        await new Promise((resolve) => setTimeout(resolve, 50));
      });

      vi.mocked(fetchTokenBalance).mockClear();
      await act(async () => {
        await exposed!.refreshTokenBalances();
      });

      expect(fetchTokenBalance).not.toHaveBeenCalled();
      for (const token of DEFAULT_TOKENS) {
        const balance = exposed!.tokenBalances[tokenKeyOf(token)];
        expect(balance?.status).toBe('unavailable');
        expect(balance?.reason).toBe('devnet-no-tokens');
      }
    } finally {
      await mounted.cleanup();
    }
  });

  it('boots into devnet when the flag is set and rehydrates devnet addresses', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const first = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      await act(async () => {
        await exposed!.setDevnetEnabled(true);
      });
      expect(exposed!.vaultAddresses.btc[0]).toMatch(/^tb1q/);
    } finally {
      await first.cleanup();
    }

    // Remount with the flag still set: the devnet addresses rehydrate
    // from the devnet record without a fresh derivation.
    const second = await mountProvider();
    try {
      expect(exposed!.devnetEnabled).toBe(true);
      expect(exposed!.vaultAddresses.btc[0]).toMatch(/^tb1q/);
      expect(exposed!.vaultAddresses.ton[0]).toMatch(/^0Q/);
    } finally {
      await second.cleanup();
    }
  });
});

describe('receive indices', () => {
  // Lane C, item 8: the HD wallet gives a fresh receiving address (and QR)
  // for each payment, derived from the next unused address index. The
  // record is sparse — a chain with no stored index is at index 0.
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
    vi.mocked(getAdapter).mockImplementation(
      (() => undefined) as unknown as typeof getAdapter,
    );
  });

  // A002: payment issuance fails closed when the candidate probe is
  // unverifiable (no adapter), so batch tests that exercise issuance
  // itself mock an adapter that definitively reports every candidate
  // unused. The unknown variant reports a probe error instead.
  const mockProbeAdapters = (balanceStatus: 'ok' | 'error') => {
    // BR-05: the candidate probe also reads token balances.
    vi.mocked(fetchTokenBalances).mockImplementation(
      (async (input: { tokens: unknown[] }) =>
        balanceStatus === 'ok'
          ? input.tokens.map(() => ({
              status: 'ok',
              data: { valueBaseUnits: '0' },
            }))
          : input.tokens.map(() => ({
              status: 'error',
              reason: 'probe down',
            }))) as unknown as typeof fetchTokenBalances,
    );
    vi.mocked(getAdapter).mockImplementation(
      (() => ({
        getBalance: async () =>
          balanceStatus === 'ok'
            ? { status: 'ok', data: { valueBaseUnits: '0' } }
            : { status: 'error', reason: 'probe down' },
        getHistory: async () => ({ status: 'ok', data: [] }),
      })) as unknown as typeof getAdapter,
    );
  };

  it('starts at index 0 for every chain', () => {
    const indices = readReceiveIndices();
    for (const chain of [
      'btc', 'eth', 'trx', 'ton', 'sol', 'bsc', 'matic', 'arb', 'op',
      'base', 'avax', 'ltc', 'doge',
    ] as const) {
      expect(indices[chain] ?? 0).toBe(0);
    }
  });

  it('advances one chain without touching the others', () => {
    const next = nextReceiveIndex('eth', readReceiveIndices());
    expect(next).toBe(1);
    writeReceiveIndices({ ...readReceiveIndices(), eth: next });
    expect(readReceiveIndices().eth).toBe(1);
    expect(readReceiveIndices().btc ?? 0).toBe(0);
  });

  it('treats corrupt storage as all-zero instead of throwing', () => {
    localStorage.setItem(RECEIVE_INDEX_KEY, 'not-json{');
    expect(readReceiveIndices().eth ?? 0).toBe(0);
    localStorage.setItem(
      RECEIVE_INDEX_KEY,
      JSON.stringify({ version: 1, eth: 'x', btc: -2 }),
    );
    const indices = readReceiveIndices();
    expect(indices.eth ?? 0).toBe(0);
    expect(indices.btc ?? 0).toBe(0);
  });

  it('resets every chain to index 0', () => {
    writeReceiveIndices({ eth: 3, btc: 2 });
    resetReceiveIndices();
    expect(readReceiveIndices().eth ?? 0).toBe(0);
    expect(readReceiveIndices().btc ?? 0).toBe(0);
  });

  // A002: the counter is the only thing keeping an issued-but-unpaid
  // address from being handed out again on this device, so it must
  // never move backwards through an ordinary write — a stale tab
  // writing its older map used to erase another tab's issuance.
  it('merges counters per chain and never writes a lower index', () => {
    expect(
      mergeReceiveIndices({ eth: 5, btc: 1 }, { eth: 2, sol: 3 }),
    ).toEqual({ eth: 5, btc: 1, sol: 3 });
    writeReceiveIndices({ eth: 5, btc: 2 });
    // A stale tab's whole-map write: eth must stay at 5, while its
    // newer btc value still lands.
    writeReceiveIndices({ eth: 1, btc: 4 });
    expect(readReceiveIndices()).toEqual({ eth: 5, btc: 4 });
  });

  it('rolls back only its own candidate, never another tab issuance', () => {
    // This attempt allocated eth 6 from 5 and failed closed; the
    // stored counter still holds 6, so it returns to 5.
    writeReceiveIndices({ eth: 6, btc: 2 });
    expect(rollbackReceiveIndices({ eth: 5 }, { eth: 6 })).toEqual({
      eth: 5,
      btc: 2,
    });
    expect(readReceiveIndices()).toEqual({ eth: 5, btc: 2 });
    // Another tab issued eth 7 while this attempt was probing its
    // candidate 6: rolling back must keep 7 issued, not restore 5
    // and let 6 and 7 be handed out again.
    writeReceiveIndices({ eth: 7 });
    expect(rollbackReceiveIndices({ eth: 5 }, { eth: 6 }).eth).toBe(7);
    expect(readReceiveIndices().eth).toBe(7);
  });

  it('names the unpaid cross-device residual in the warning', () => {
    // The on-chain probe cannot see an unpaid issuance, so the
    // warning shown at payment creation and Receive rotation must
    // say so plainly instead of implying fresh means unique.
    expect(FRESH_ADDRESS_DEVICE_WARNING).toContain('another device');
    expect(FRESH_ADDRESS_DEVICE_WARNING).toContain('unpaid payment link');
    expect(FRESH_ADDRESS_DEVICE_WARNING).toContain('from one device');
    // And what this device now does about it, without implying the
    // other device is covered.
    expect(FRESH_ADDRESS_DEVICE_WARNING).toContain(
      'remembers addresses it issued',
    );
  });

  it('derives fresh addresses for several chains in one batch (L-02)', async () => {
    // The batched path payment-create "all" mode uses: every chain's
    // index advances in one write, one receive refresh derives them
    // all, and every fresh address is recorded as discovered — the
    // same work as a single-chain creation, instead of one full
    // refresh per chain. The probe adapter reports both candidates
    // definitively unused — without one, payment issuance fails
    // closed as unverifiable and this derivation test cannot run.
    mockProbeAdapters('ok');
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      let fresh: Partial<Record<string, string | null>> | undefined;
      await act(async () => {
        fresh = await exposed!.createFreshReceiveAddresses(['eth', 'sol']);
      });
      const expected = await deriveAddressesAt(
        VECTOR_MNEMONIC,
        'TREZOR',
        0,
        1,
      );
      expect(fresh?.eth).toBe(expected.eth);
      expect(fresh?.sol).toBe(expected.sol);
      expect(fresh?.eth).not.toBe(VECTOR_ETH);
      // Both indices advanced together; the others stayed at 0.
      expect(exposed!.receiveIndices.eth).toBe(1);
      expect(exposed!.receiveIndices.sol).toBe(1);
      expect(exposed!.receiveIndices.btc ?? 0).toBe(0);
      // State carries the fresh addresses, and both are recorded as
      // discovered at index 1.
      expect(exposed!.receiveAddresses.eth).toBe(expected.eth);
      expect(exposed!.receiveAddresses.sol).toBe(expected.sol);
      expect(exposed!.discoveredReceiveAddresses.eth).toEqual([
        { index: 1, address: expected.eth },
      ]);
      expect(exposed!.discoveredReceiveAddresses.sol).toEqual([
        { index: 1, address: expected.sol },
      ]);
    } finally {
      await mounted.cleanup();
    }
  });

  it('allocates past another tab counter and serialises concurrent issuance (A002)', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      // Another tab issued up to eth index 5 after this tab loaded
      // (its state still says 0) and left those links unpaid, so
      // nothing on-chain marks them used. Allocating from state
      // alone would reissue index 1; issuance must merge the
      // stored counter first. Two concurrent rotations must then
      // take 6 and 7, never both take 6. Plain rotation is used
      // here because it may issue when the probe is unverifiable
      // (no adapter in this harness); payment issuance shares the
      // same merged, serialised allocation and fails closed on
      // that probe instead.
      writeReceiveIndices({ eth: 5 });
      await act(async () => {
        await Promise.all([
          exposed!.nextReceiveAddress('eth'),
          exposed!.nextReceiveAddress('eth'),
        ]);
      });
      const at6 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 6);
      const at7 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 7);
      expect(exposed!.discoveredReceiveAddresses.eth).toEqual([
        { index: 6, address: at6.eth },
        { index: 7, address: at7.eth },
      ]);
      expect(exposed!.receiveAddresses.eth).toBe(at7.eth);
      expect(exposed!.receiveIndices.eth).toBe(7);
      expect(readReceiveIndices().eth).toBe(7);
    } finally {
      await mounted.cleanup();
    }
  });

  it('distinguishes a damaged counter from a missing one (A002)', () => {
    expect(receiveIndicesStorageCorrupt()).toBe(false);
    writeReceiveIndices({ eth: 2 });
    expect(receiveIndicesStorageCorrupt()).toBe(false);
    localStorage.setItem(RECEIVE_INDEX_KEY, 'not-json{');
    expect(receiveIndicesStorageCorrupt()).toBe(true);
    localStorage.setItem(
      RECEIVE_INDEX_KEY,
      JSON.stringify({ version: 1, eth: 'x' }),
    );
    expect(receiveIndicesStorageCorrupt()).toBe(true);
    localStorage.setItem(
      RECEIVE_INDEX_KEY,
      JSON.stringify({ version: 99, eth: 2 }),
    );
    expect(receiveIndicesStorageCorrupt()).toBe(true);
  });

  it('never reissues an unpaid address after a vault reset on this device (A002)', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      // Two unpaid issuances: nothing on-chain marks them used and
      // plain rotation issues with an unverifiable probe here.
      await act(async () => {
        await exposed!.nextReceiveAddress('eth');
        await exposed!.nextReceiveAddress('eth');
      });
      expect(exposed!.receiveIndices.eth).toBe(2);
      const at2 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 2);
      expect(exposed!.receiveAddresses.eth).toBe(at2.eth);
      // Vault delete/re-import of the same phrase resets the counter
      // and the discovered record. The registry must survive and
      // allocation must jump past both unpaid indices, not restart
      // at 1 and hand an unpaid link's address to a new payer.
      await act(async () => {
        exposed!.resetReceiveRotation();
      });
      expect(readReceiveIndices().eth ?? 0).toBe(0);
      expect(
        localStorage.getItem(ISSUED_ADDRESS_REGISTRY_KEY),
      ).not.toBeNull();
      await act(async () => {
        await exposed!.nextReceiveAddress('eth');
      });
      const at3 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 3);
      expect(exposed!.receiveIndices.eth).toBe(3);
      expect(exposed!.receiveAddresses.eth).toBe(at3.eth);
    } finally {
      await mounted.cleanup();
    }
    // WASM derivation + three rotations run just over the 5 s
    // default on loaded CI runners (5.3 s observed); harness
    // budget, not a product gate.
  }, 30000);

  it('allocates past the registry floor after counter and discovered loss (A002)', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const first = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
        await exposed!.nextReceiveAddress('eth');
      });
      expect(exposed!.receiveIndices.eth).toBe(1);
    } finally {
      await first.cleanup();
    }
    // Counter and discovered records lost (storage eviction, partial
    // clear); the registry alone remembers index 1 was issued.
    localStorage.removeItem(RECEIVE_INDEX_KEY);
    localStorage.removeItem('chameleonkit-discovered-receive:v1');
    const second = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
        await exposed!.nextReceiveAddress('eth');
      });
      const at2 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 2);
      expect(exposed!.receiveIndices.eth).toBe(2);
      expect(exposed!.receiveAddresses.eth).toBe(at2.eth);
    } finally {
      await second.cleanup();
    }
  });

  it('fails closed on a damaged counter or registry, recovers on reset (A002)', async () => {
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      localStorage.setItem(RECEIVE_INDEX_KEY, 'not-json{');
      await act(async () => {
        await expect(exposed!.nextReceiveAddress('eth')).rejects.toThrow(
          /damaged/,
        );
      });
      // Nothing allocated, nothing issued.
      expect(exposed!.receiveIndices.eth ?? 0).toBe(0);
      localStorage.removeItem(RECEIVE_INDEX_KEY);
      localStorage.setItem(ISSUED_ADDRESS_REGISTRY_KEY, 'not-json{');
      await act(async () => {
        await expect(
          exposed!.createFreshReceiveAddresses(['eth']),
        ).rejects.toThrow(/damaged/);
      });
      expect(exposed!.receiveIndices.eth ?? 0).toBe(0);
      // The explicit vault reset is the recovery: it clears the
      // corrupt registry (a valid one would survive) and issuance
      // works again.
      await act(async () => {
        exposed!.resetReceiveRotation();
        await exposed!.nextReceiveAddress('eth');
      });
      expect(exposed!.receiveIndices.eth).toBe(1);
    } finally {
      await mounted.cleanup();
    }
  });

  it('batch issuance skips registry indices after a reset (A002)', async () => {
    mockProbeAdapters('ok');
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      let fresh: Partial<Record<string, string | null>> | undefined;
      await act(async () => {
        fresh = await exposed!.createFreshReceiveAddresses(['eth', 'sol']);
      });
      const at1 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 1);
      expect(fresh?.eth).toBe(at1.eth);
      expect(fresh?.sol).toBe(at1.sol);
      await act(async () => {
        exposed!.resetReceiveRotation();
        fresh = await exposed!.createFreshReceiveAddresses(['eth', 'sol']);
      });
      const at2 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 2);
      expect(fresh?.eth).toBe(at2.eth);
      expect(fresh?.sol).toBe(at2.sol);
      expect(exposed!.receiveIndices.eth).toBe(2);
      expect(exposed!.receiveIndices.sol).toBe(2);
    } finally {
      await mounted.cleanup();
    }
  });

  it('a probe-failed rotation candidate is burned, never reissued (A002)', async () => {
    // A rotation candidate is shown on the Receive screen before
    // the probe answers, so it is recorded in the registry first.
    // The probe error rolls the counter back, but the retry must
    // skip the burned index instead of handing an address someone
    // may have copied to a different payer. (Payment issuance
    // records after its probe instead, so a deterministically
    // unverifiable chain does not burn an index per attempt.)
    mockProbeAdapters('error');
    await createVault(VECTOR_MNEMONIC, TEST_PASSWORD, TEST_PROFILES, 'TREZOR');
    const mounted = await mountProvider();
    try {
      await act(async () => {
        await exposed!.refreshVaultAccounts();
      });
      await act(async () => {
        await expect(exposed!.nextReceiveAddress('eth')).rejects.toThrow(
          /already used/,
        );
      });
      expect(readReceiveIndices().eth ?? 0).toBe(0);
      mockProbeAdapters('ok');
      await act(async () => {
        await exposed!.nextReceiveAddress('eth');
      });
      const at2 = await deriveAddressesAt(VECTOR_MNEMONIC, 'TREZOR', 0, 2);
      expect(exposed!.receiveAddresses.eth).toBe(at2.eth);
      expect(exposed!.receiveIndices.eth).toBe(2);
    } finally {
      await mounted.cleanup();
    }
  });
});
