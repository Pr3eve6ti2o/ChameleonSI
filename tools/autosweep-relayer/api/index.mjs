// Vercel serverless entry (stateless mode).
// Deploy this folder as its own Vercel project; set the AUTOSWEEP_*
// environment variables in the project settings. The merchant system
// holds the invoice list and POSTs it to /api/sweep — Vercel functions
// have no persistent disk, so stored mode belongs on a VPS instead.
// There is deliberately no Vercel cron entry: a cron invocation has
// no invoice list to sweep in stateless mode, so it would sweep
// nothing. Trigger /api/sweep from checkout completion or an external
// scheduler (Hobby cron is once-a-day at most anyway, and Hobby is
// non-commercial use only). See README.md in this folder.
import { apiKeyMatches, createSerialQueue, loadConfig, Relayer } from '../src/relayer.mjs';
import { TronRelayer, loadTronConfig } from '../src/tron.mjs';

let relayer;
let tronRelayer;
let tronChecked = false;
function getRelayer() {
  if (!relayer) relayer = new Relayer(loadConfig());
  return relayer;
}
function getTronRelayer() {
  if (!tronChecked) {
    tronChecked = true;
    const tronConfig = loadTronConfig();
    if (tronConfig) tronRelayer = new TronRelayer(tronConfig);
  }
  return tronRelayer;
}
const isTronChainId = (chainId) => typeof chainId === 'string' && chainId.startsWith('tron-');
// In-process guard: concurrent invocations on one warm instance
// serialise their sweeps instead of interleaving nonce reads.
// Across instances this cannot coordinate — run one instance per
// gas key, or give each instance its own gas key (README).
const serialiseSweep = createSerialQueue();

export default async function handler(req, res) {
  const path = new URL(req.url, 'http://x').pathname.replace(/^\/api/, '') || '/';
  const send = (status, body) => {
    res.statusCode = status;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(body));
  };
  try {
    const config = getRelayer().config;
    if (req.method === 'GET' && path === '/health') {
      return send(200, { ok: true, relayer: config.relayer, chains: Object.keys(config.chains).map(Number) });
    }
    if (!apiKeyMatches(config.apiKey, req.headers['x-api-key'])) {
      return send(401, { error: 'unauthorised' });
    }

    if (req.method === 'POST' && path === '/predict') {
      const { externalId, chainId, usage = 'invoice' } = req.body ?? {};
      if (typeof externalId !== 'string' || externalId.trim() === '' || externalId.length > 128) {
        return send(400, { error: 'externalId must be a string of 1..128 characters' });
      }
      if (usage !== 'invoice' && usage !== 'deposit') {
        return send(400, { error: "usage must be 'invoice' or 'deposit'" });
      }
      if (isTronChainId(chainId)) {
        const tron = getTronRelayer();
        if (!tron) return send(400, { error: 'Tron auto-sweep is not configured' });
        return send(200, {
          externalId, chainId, usage,
          address: await tron.predictVerified(externalId, usage),
        });
      }
      if (!config.chains[Number(chainId)]) {
        return send(400, { error: `unsupported chain ${chainId}` });
      }
      const address = await getRelayer().predictAddress(chainId, externalId, usage);
      return send(200, { externalId, chainId: Number(chainId), usage, address });
    }
    if (req.method === 'POST' && path === '/sweep') {
      return serialiseSweep(async () => {
      const invoices = Array.isArray(req.body?.invoices) ? req.body.invoices : [];
      // Chains concurrently: a hung chain must not stall sweeps
      // on every other network. Input order is kept.
      const batch = invoices.slice(0, 64);
      const results = new Array(invoices.length);
      invoices.slice(64).forEach((invoice, i) => {
        results[64 + i] = {
          externalId: invoice.externalId, chainId: invoice.chainId,
          action: 'deferred', error: 'batch cap 64 reached; next run',
        };
      });
      const evm = batch.map((invoice, i) => [invoice, i])
        .filter(([invoice]) => !isTronChainId(invoice.chainId));
      const tron = batch.map((invoice, i) => [invoice, i])
        .filter(([invoice]) => isTronChainId(invoice.chainId));
      await Promise.all([
        (async () => {
          const evmResults = await getRelayer().sweepAll(evm.map(([invoice]) => invoice));
          evm.forEach(([, i], position) => { results[i] = evmResults[position]; });
        })(),
        (async () => {
          for (const [invoice, i] of tron) {
            try {
              if (!getTronRelayer()) throw new Error('Tron auto-sweep is not configured');
              results[i] = await getTronRelayer().sweepInvoice(invoice);
            } catch (error) {
              results[i] = {
                externalId: invoice.externalId, chainId: invoice.chainId,
                action: 'error',
                error: String(error.message ?? error),
                revert: Boolean(error.revert),
              };
            }
          }
        })(),
      ]);
      return send(200, { results });
      });
    }
    return send(404, { error: 'not found' });
  } catch (error) {
    return send(500, { error: String(error.message ?? error) });
  }
}
