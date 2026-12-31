package com.chameleonsi.wallet.discover

/**
 * Learn catalogue (27 Dec 2026): educational material only.
 * Exchange academies, protocol guides and security/trading
 * education with direct source links. No RSS blog or
 * announcement feed is ingested here: Kraken/Gemini/Ethereum
 * Foundation blog posts are announcements, not learning
 * material, and must never surface under Learn. News keeps
 * its separate live feed unchanged.
 */
object LearnCatalog {
    private fun article(
        id: String,
        title: String,
        summary: String,
        source: String,
        host: String,
        url: String,
        category: String,
        body: String,
    ) = LiveArticle(
        id = "learn-$id",
        title = title,
        summary = summary,
        source = source,
        host = host,
        url = url,
        imageUrl = imageFor(id),
        publishedAtMillis = 0L,
        category = category,
        body = body,
    )

    // images071: every Learn row carries a real image.
    // Article covers verified from publisher og:image /
    // page images 27 Dec 2026; where a publisher exposes
    // no cover (Coinbase bot-wall, MetaMask support,
    // Binance glossary), the source's official favicon
    // is used instead of an initial. Chainlink uses the
    // PNG page image, not the AVIF og:image (AVIF fails
    // below API 31; minSdk is 26).
    private fun imageFor(id: String): String = when (id) {
        "coinbase-wallet", "coinbase-secure-wallet",
        "coinbase-staking", "coinbase-cryptocurrency" ->
            "https://www.coinbase.com/apple-touch-icon.png"
        "ethereum-security", "ethereum-gas", "ethereum-ether" ->
            "https://ethereum.org/_next/image?url=%2Fimages%2Fhome%2Fhero.png&w=828&q=75"
        "ethereum-network" ->
            "https://ethereum.org/_next/image?url=%2Fimages%2Fhome%2Fhero.png&w=828&q=75"
        "bitcoin-secure-wallet" ->
            "https://bitcoin.org/img/icons/opengraph-card.png"
        "kraken-web3-wallets" ->
            "https://assets-cms.kraken.com/images/51n36hrp/facade/c4867d48a97074a1a56b73ee0d6846bbc482754b-1200x800.png?w=840&fit=min&fm=webp"
        "kraken-custody" ->
            "https://assets-cms.kraken.com/images/51n36hrp/facade/6420edf0ba46831a7cd710fd7433a0738a9cc35d-1960x1103.png?w=840&fit=min&fm=webp"
        "kraken-defi-safety" ->
            "https://assets-cms.kraken.com/images/51n36hrp/facade/92053a30c556403269ca9950a94180ea4395def3-1716x1144.jpg?w=840&fit=min&fm=webp"
        "kraken-staking" ->
            "https://assets-cms.kraken.com/images/51n36hrp/facade/fb7be0bec460a4c04256ee14d1e84bc4f53fac01-1600x900.png?w=840&fit=min&fm=webp"
        "ledger-hardware" ->
            "https://ledger-wp-website-s3-prd.ledger.com/uploads/2023/02/09_Security_Thumb_No-title.jpg"
        "ledger-approvals" ->
            "https://support.ledger.com/sfsites/c/cms/delivery/media/MC3DX4Y6X325CALHLL77QYJ3YJVY?width=180&height=180"
        "metamask-token-safety" ->
            "https://metamask.com/favicons/default/apple-touch-icon.png"
        "binance-market-order" ->
            // recheck076: favicon.ico is undecodable by
            // Coil/BitmapFactory (initial fallback on
            // phone); verified PNG logo instead.
            "https://bin.bnbstatic.com/static/images/common/logo.png"
        "binance-impermanent-loss" ->
            "https://bin.bnbstatic.com/static/images/common/logo.png"
        "binance-uniswap" ->
            "https://bin.bnbstatic.com/static/images/common/logo.png"
        "uniswap-how" ->
            "https://developers.uniswap.org/opengraph.png"
        "gemini-defi-web3" ->
            "https://images.ctfassets.net/0idwgenf7ije/7wiYXva5K7HvWhaPWWSym/74ab35d494a0a9c47e04ac1712197009/What_is_the_Difference_Between_Metaverse_and_Web3__NFTs_.png?fm=webp"
        "solana-staking" ->
            "https://solana.com/images/learn/how_staking_works.webp"
        "solana-send-receive" ->
            "https://solana.com/images/learn/sending_sol.webp"
        "chainlink-oracles" ->
            "https://cdn.prod.website-files.com/5f75fe1dce99248be5a892db/6980c47f069f11baabf0e7d5_69ada0c0.png"
        else -> "https://ethereum.org/_next/image?url=%2Fimages%2Fhome%2Fhero.png&w=828&q=75"
    }

    val articles: List<LiveArticle> = listOf(
        article(
            "coinbase-wallet", "What is a crypto wallet?",
            "Private keys, wallet types and how sending and receiving work.",
            "Coinbase Learn", "www.coinbase.com",
            "https://www.coinbase.com/learn/crypto-basics/what-is-a-crypto-wallet",
            "Wallets",
            "A crypto wallet protects the private keys that authorise transactions. " +
                "Coins remain recorded on the blockchain; the key proves control. " +
                "Custodial, software and hardware wallets differ in who holds that key " +
                "and how exposed it is to online attack.",
        ),
        article(
            "coinbase-secure-wallet", "How to keep your self-custody wallet secure",
            "Recovery phrase, locking, dApp permissions and network safety.",
            "Coinbase Learn", "www.coinbase.com",
            "https://www.coinbase.com/learn/wallet/tips-to-keep-wallet-secure",
            "Security",
            "Keep the recovery phrase private and offline, lock the wallet when idle, " +
                "review connected dApps and avoid untrusted networks. Anyone with the " +
                "recovery phrase can recreate the wallet and move its assets.",
        ),
        article(
            "ethereum-security", "How to keep your crypto safe on Ethereum",
            "Recovery phrase, signing checks and common Ethereum scams.",
            "Ethereum.org", "ethereum.org",
            "https://ethereum.org/security/ethereum/",
            "Security",
            "The recovery phrase is the master key. Read every signing request, verify " +
                "the contract and amount, and treat unexpected approvals, airdrops and " +
                "support messages as hostile until proven otherwise.",
        ),
        article(
            "bitcoin-secure-wallet", "Securing your wallet",
            "Backups, encryption, cold storage and multisig for Bitcoin.",
            "Bitcoin.org", "bitcoin.org",
            "https://bitcoin.org/en/secure-your-wallet",
            "Security",
            "Keep everyday amounts separate from savings, back up the complete wallet, " +
                "encrypt online backups and use offline or multisig storage for larger " +
                "balances. A single backup location is a single point of failure.",
        ),
        article(
            "kraken-web3-wallets", "Web3 wallets: A complete guide",
            "Custodial and non-custodial wallets, keys and seed phrases.",
            "Kraken Learn", "www.kraken.com",
            "https://www.kraken.com/learn/web3-wallets",
            "Wallets",
            "A non-custodial wallet leaves private-key control with the owner. Public " +
                "addresses receive assets; passwords unlock the app; the seed phrase " +
                "restores the keys and must never be shared.",
        ),
        article(
            "kraken-custody", "Custodial vs. non-custodial wallets",
            "Who controls the private keys, and what each model risks.",
            "Kraken Learn", "www.kraken.com",
            "https://www.kraken.com/learn/custodial-non-custodial-crypto-wallet",
            "Wallets",
            "Custodial wallets delegate key security to a provider. Non-custodial " +
                "wallets remove that counterparty but make backup and signing discipline " +
                "the owner's responsibility.",
        ),
        article(
            "ledger-hardware", "Security tips for hardware wallets",
            "Recovery phrase handling and hardware-wallet best practice.",
            "Ledger Academy", "www.ledger.com",
            "https://www.ledger.com/academy/hardwarewallet/best-practices-when-using-a-hardware-wallet",
            "Security",
            "Never photograph, type or share the recovery phrase. Hardware signing " +
                "reduces online key exposure but does not protect against signing a " +
                "malicious transaction or surrendering the phrase.",
        ),
        article(
            "ledger-approvals", "How to revoke token approvals",
            "Find spender permissions and revoke ERC-20, ERC-721 and ERC-1155 approvals.",
            "Ledger Academy", "support.ledger.com",
            "https://support.ledger.com/article/8700644160925-zd",
            "Security",
            "Approvals let spender contracts move approved tokens or NFTs. Review the " +
                "token, spender and allowance, revoke unused permissions, and confirm " +
                "the revocation transaction on the correct network.",
        ),
        article(
            "metamask-token-safety", "Token safety practices",
            "Airdrop scams, unknown tokens and recovery-phrase phishing.",
            "MetaMask Learn", "support.metamask.com",
            "https://support.metamask.com/managing-my-tokens/token-safety-practices/",
            "Security",
            "Unknown airdropped tokens are often bait. Do not follow their links or " +
                "enter a recovery phrase to claim value; leaving scam tokens untouched " +
                "is usually the safest action.",
        ),
        article(
            "binance-market-order", "Market order",
            "Immediate execution, order-book liquidity and slippage.",
            "Binance Academy", "www.binance.com",
            "https://www.binance.com/en/academy/glossary/market-order",
            "Trading",
            "A market order takes the best available order-book prices immediately. " +
                "Large or illiquid orders walk through price levels, so average fill " +
                "price can differ materially from the displayed price.",
        ),
        article(
            "binance-impermanent-loss", "Impermanent Loss Explained",
            "Liquidity-pool divergence, worked examples and fee offsets.",
            "Binance Academy", "www.binance.com",
            "https://www.binance.com/en/academy/articles/impermanent-loss-explained",
            "DeFi",
            "When pooled asset prices diverge, automated rebalancing can leave a " +
                "liquidity provider with less value than holding. Trading fees may " +
                "offset the difference; withdrawing crystallises it.",
        ),
        article(
            "binance-uniswap", "What Is Uniswap and How Does It Work?",
            "AMM pricing, liquidity pools, fee tiers and impermanent loss.",
            "Binance Academy", "www.binance.com",
            "https://www.binance.com/en/academy/articles/what-is-uniswap-and-how-does-it-work",
            "DeFi",
            "Uniswap prices swaps from pool reserves rather than an order book. " +
                "Liquidity providers earn fees but carry price-divergence and smart-" +
                "contract risk.",
        ),
        article(
            "uniswap-how", "How Uniswap Works",
            "Constant-product pools, price impact and LP fees from protocol docs.",
            "Uniswap Docs", "developers.uniswap.org",
            "https://developers.uniswap.org/docs/get-started/concepts/how-uniswap-works",
            "DeFi",
            "Pool reserves and the constant-product rule determine execution price. " +
                "Trade size relative to reserves drives price impact; fees compensate " +
                "liquidity providers for capital and divergence risk.",
        ),
        article(
            "kraken-defi-safety", "How to stay safe in DeFi",
            "Smart-contract, approval, volatility and platform risks.",
            "Kraken Learn", "www.kraken.com",
            "https://www.kraken.com/learn/how-to-stay-safe-in-defi",
            "DeFi",
            "DeFi removes intermediaries but not risk: contract bugs, malicious " +
                "approvals, oracle failures, liquidation and volatile collateral can " +
                "all produce permanent loss.",
        ),
        article(
            "gemini-defi-web3", "The Differences Between DeFi and Web3 Explained",
            "DEXs, lending, staking and non-custodial finance within Web3.",
            "Gemini Cryptopedia", "www.gemini.com",
            "https://www.gemini.com/cryptopedia/defi-and-web3-explained-defi-crypto-options-web3-crypto",
            "DeFi",
            "DeFi is the financial subset of Web3: trading, lending, borrowing and " +
                "staking through smart contracts, normally while users retain custody " +
                "of their keys.",
        ),
        article(
            "coinbase-staking", "What is staking?",
            "Proof-of-stake rewards, validators and delegation.",
            "Coinbase Learn", "www.coinbase.com",
            "https://www.coinbase.com/learn/crypto-basics/what-is-staking",
            "Staking",
            "Staking delegates assets to network validation. Rewards come from the " +
                "protocol, while lockups, validator performance, slashing rules and " +
                "asset volatility determine the real risk.",
        ),
        article(
            "kraken-staking", "What is crypto staking?",
            "Validator rewards, slashing, lockups and staking risks.",
            "Kraken Learn", "www.kraken.com",
            "https://www.kraken.com/learn/what-is-crypto-staking",
            "Staking",
            "Proof-of-stake networks reward validators and delegators for securing " +
                "the ledger. Returns are not interest: market, lockup, platform and " +
                "slashing risks remain.",
        ),
        article(
            "solana-staking", "What is Staking?",
            "Solana delegation, validator choice, rewards and unstaking.",
            "Solana Learn", "solana.com",
            "https://solana.com/learn/what-is-staking",
            "Staking",
            "Delegated SOL helps validators secure Solana and earns protocol rewards. " +
                "Validator commission, performance, epoch timing and cooldown affect " +
                "the outcome; delegation does not transfer ownership.",
        ),
        article(
            "ethereum-gas", "Ethereum fees: what is gas and how to pay less?",
            "Base fee, priority fee, gas units and layer-2 cost reduction.",
            "Ethereum.org", "ethereum.org",
            "https://ethereum.org/gas/",
            "Networks",
            "Gas measures computation. Total fee is gas used multiplied by base plus " +
                "priority fee; congestion raises the base fee, while layer-2 batching " +
                "shares Ethereum settlement cost.",
        ),
        article(
            "ethereum-network", "What is the Ethereum network?",
            "Wallets, fees, staking and how Ethereum settles transactions.",
            "Ethereum.org", "ethereum.org",
            "https://ethereum.org/what-is-the-ethereum-network/",
            "Networks",
            "Ethereum is a decentralised execution and settlement network. Wallets " +
                "sign transactions, gas prices computation, and staked validators " +
                "secure block production.",
        ),
        article(
            "ethereum-ether", "What is Ether (ETH)?",
            "Gas, staking collateral and ETH's role across Ethereum applications.",
            "Ethereum.org", "ethereum.org",
            "https://ethereum.org/what-is-ether/",
            "Networks",
            "ETH pays network fees, secures proof-of-stake validation and acts as " +
                "collateral and money inside Ethereum applications. Holding tokens " +
                "does not remove the need for ETH to transact.",
        ),
        article(
            "solana-send-receive", "Sending and Receiving SOL",
            "Solana addresses, transfers and transaction confirmation.",
            "Solana Learn", "solana.com",
            "https://solana.com/learn/sending-and-receiving-sol",
            "Networks",
            "A Solana address is public and safe to share for receiving. Before " +
                "sending, verify the full recipient address, asset and network; " +
                "confirmed transfers cannot be reversed by support.",
        ),
        article(
            "chainlink-oracles", "What Is an Oracle in Blockchain?",
            "The oracle problem, decentralised data delivery and DeFi price feeds.",
            "Chainlink Education", "chain.link",
            "https://chain.link/education/blockchain-oracles",
            "DeFi",
            "Smart contracts cannot fetch external data by themselves. Oracle " +
                "networks retrieve, verify and publish data onchain; feed design and " +
                "manipulation resistance are core DeFi risks.",
        ),
        article(
            "coinbase-cryptocurrency", "What is cryptocurrency?",
            "Digital assets, blockchains and private-key ownership.",
            "Coinbase Learn", "www.coinbase.com",
            "https://www.coinbase.com/learn/crypto-basics/what-is-cryptocurrency",
            "Wallets",
            "Cryptocurrencies are digital assets recorded on blockchains. Ownership " +
                "is controlled by private keys, transfers are authorised by signatures, " +
                "and market value can move independently of network utility.",
        ),
    )

    val sources: Set<String> = articles.map { it.source }.toSet()
}
