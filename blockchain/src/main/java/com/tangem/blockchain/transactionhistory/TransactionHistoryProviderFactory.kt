package com.tangem.blockchain.transactionhistory

import com.tangem.blockchain.blockchains.kaspa.KaspaProvidersBuilder
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcClient
import com.tangem.blockchain.blockchains.xrp.network.XrpNetworkProvider
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.network.blockbook.config.DogecoinMockBlockBookConfig
import com.tangem.blockchain.network.blockbook.config.NowNodesConfig
import com.tangem.blockchain.network.blockbook.network.BlockBookApi
import com.tangem.blockchain.network.createRetrofitInstance
import com.tangem.blockchain.transactionhistory.blockchains.algorand.AlgorandTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.algorand.network.AlgorandIndexerApi
import com.tangem.blockchain.transactionhistory.blockchains.bitcoin.BitcoinTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.ethereum.EthereumTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.kaspa.KaspaTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.kaspa.network.KaspaApiService
import com.tangem.blockchain.transactionhistory.blockchains.polygon.EtherscanTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.polygon.network.EtherScanApi
import com.tangem.blockchain.transactionhistory.blockchains.solana.SolanaTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.tron.TronTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.blockchains.xrp.XrpTransactionHistoryProvider

internal object TransactionHistoryProviderFactory {

    @Suppress("CyclomaticComplexMethod")
    fun makeProvider(blockchain: Blockchain, config: BlockchainSdkConfig): TransactionHistoryProvider {
        if (blockchain.isEtherscanCompatible()) {
            return createEtherscanProvider(blockchain, config)
        }
        return when (blockchain) {
            Blockchain.Bitcoin,
            Blockchain.Litecoin,
            Blockchain.Dogecoin,
            Blockchain.Dash,
            Blockchain.BitcoinCash,
            -> createBitcoinProvider(blockchain, config)

            Blockchain.Ethereum,
            Blockchain.EthereumClassic,
            Blockchain.Arbitrum,
            Blockchain.Avalanche,
            Blockchain.EthereumPow,
            -> createEthereumProvider(blockchain, config)

            Blockchain.Algorand -> createAlgorandProvider(blockchain, config)

            Blockchain.Tron -> createTronProvider(blockchain, config)

            Blockchain.Koinos -> createKoinosProvider()

            Blockchain.Kaspa, Blockchain.KaspaTestnet -> createKaspaProvider(blockchain)

            Blockchain.Solana -> if (DepsContainer.blockchainFeatureToggles.isSolanaTxHistoryEnabled) {
                createSolanaProvider(blockchain, config)
            } else {
                DefaultTransactionHistoryProvider
            }

            Blockchain.Monad -> if (DepsContainer.blockchainFeatureToggles.isMonadEnabled) {
                createEtherscanProvider(blockchain, config)
            } else {
                DefaultTransactionHistoryProvider
            }

            Blockchain.ZkSyncEra -> createZkSyncExplorerProvider(blockchain)

            Blockchain.Adi, Blockchain.AdiTestnet -> createAdiExplorerProvider(blockchain)

            Blockchain.Igra, Blockchain.IgraTestnet -> createIgraExplorerProvider(blockchain)

            Blockchain.Electroneum,
            Blockchain.ElectroneumTestnet,
            -> createElectroneumExplorerProvider(blockchain)

            Blockchain.Zeniq -> createZeniqExplorerProvider(blockchain)

            Blockchain.Onyx, Blockchain.OnyxTestnet -> createOnyxExplorerProvider(blockchain)

            Blockchain.Ink, Blockchain.InkTestnet -> createInkExplorerProvider(blockchain)

            else -> DefaultTransactionHistoryProvider
        }
    }

    /**

     * the already built [networkProvider] instead of the raw [BlockchainSdkConfig].
     */
    fun makeXrpProvider(blockchain: Blockchain, networkProvider: XrpNetworkProvider): TransactionHistoryProvider {
        return if (DepsContainer.blockchainFeatureToggles.isXrpTxHistoryEnabled) {
            XrpTransactionHistoryProvider(blockchain = blockchain, networkProvider = networkProvider)
        } else {
            DefaultTransactionHistoryProvider
        }
    }

    fun makeDogecoinMockProvider(blockchain: Blockchain): TransactionHistoryProvider {
        return BitcoinTransactionHistoryProvider(
            blockchain = blockchain,
            blockBookApi = BlockBookApi(blockchain = blockchain, config = DogecoinMockBlockBookConfig()),
        )
    }

    private fun Blockchain.isEtherscanCompatible(): Boolean {
        return when (this) {
            Blockchain.ApeChain,
            Blockchain.Base,
            Blockchain.Blast,
            Blockchain.Gnosis,
            Blockchain.Hyperliquid,
            Blockchain.Mantle,
            Blockchain.Moonbeam,
            Blockchain.Moonriver,
            Blockchain.Optimism,
            Blockchain.PolygonZkEVM,
            Blockchain.Polygon,
            Blockchain.Scroll,
            Blockchain.Sonic,
            Blockchain.XDC,
            Blockchain.BSC,
            Blockchain.Katana,
            -> true
            else -> false
        }
    }

    private fun createBitcoinProvider(blockchain: Blockchain, config: BlockchainSdkConfig): TransactionHistoryProvider {
        val blockBookApi =
            createBlockBookApiWithNowNodesConfig(blockchain, config) ?: return DefaultTransactionHistoryProvider
        return BitcoinTransactionHistoryProvider(blockchain = blockchain, blockBookApi = blockBookApi)
    }

    private fun createEthereumProvider(
        blockchain: Blockchain,
        config: BlockchainSdkConfig,
    ): TransactionHistoryProvider {
        val blockBookApi =
            createBlockBookApiWithNowNodesConfig(blockchain, config) ?: return DefaultTransactionHistoryProvider
        return EthereumTransactionHistoryProvider(blockchain = blockchain, blockBookApi = blockBookApi)
    }

    private fun createAlgorandProvider(
        blockchain: Blockchain,
        config: BlockchainSdkConfig,
    ): TransactionHistoryProvider {
        val nowNodesApiKey = config.nowNodeCredentials?.apiKey ?: return DefaultTransactionHistoryProvider
        return AlgorandTransactionHistoryProvider(
            blockchain = blockchain,
            algorandIndexerApi = createRetrofitInstance(
                baseUrl = "https://algo-index.nownodes.io/$nowNodesApiKey/",
            ).create(AlgorandIndexerApi::class.java),
        )
    }

    private fun createTronProvider(blockchain: Blockchain, config: BlockchainSdkConfig): TransactionHistoryProvider {
        val blockBookApi =
            createBlockBookApiWithNowNodesConfig(blockchain, config) ?: return DefaultTransactionHistoryProvider
        return TronTransactionHistoryProvider(blockchain = blockchain, blockBookApi = blockBookApi)
    }

    private fun createEtherscanProvider(
        blockchain: Blockchain,
        config: BlockchainSdkConfig,
    ): TransactionHistoryProvider {
        val apiKey = config.etherscanApiKey ?: return DefaultTransactionHistoryProvider
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance("https://api.etherscan.io/v2/").create(EtherScanApi::class.java),
            etherscanApiKey = apiKey,
        )
    }

    private fun createZkSyncExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance("https://block-explorer-api.mainnet.zksync.io/")
                .create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createAdiExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance("https://explorer-bls.adifoundation.ai/")
                .create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createIgraExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        val baseUrl = if (blockchain.isTestnet()) {
            "https://explorer.galleon-testnet.igralabs.com/"
        } else {
            "https://explorer.igralabs.com/"
        }
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance(baseUrl).create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createZeniqExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance("https://zeniqscan.com/").create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createElectroneumExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        val baseUrl = if (blockchain.isTestnet()) {
            "https://testnet-blockexplorer.electroneum.com/"
        } else {
            "https://blockexplorer.electroneum.com/"
        }
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance(baseUrl).create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createOnyxExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        val baseUrl = if (blockchain.isTestnet()) {
            "https://testnet.explorer.goliath.net/"
        } else {
            "https://explorer.onyx.org/"
        }
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance(baseUrl).create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createInkExplorerProvider(blockchain: Blockchain): TransactionHistoryProvider {
        val baseUrl = if (blockchain.isTestnet()) {
            "https://explorer-sepolia.inkonchain.com/"
        } else {
            "https://explorer.inkonchain.com/"
        }
        return EtherscanTransactionHistoryProvider(
            blockchain = blockchain,
            api = createRetrofitInstance(baseUrl).create(EtherScanApi::class.java),
            etherscanApiKey = "",
        )
    }

    private fun createKaspaProvider(blockchain: Blockchain): KaspaTransactionHistoryProvider {
        val baseUrl = if (blockchain.isTestnet()) KaspaProvidersBuilder.TESTNET_URL else "https://api.kaspa.org/"
        return KaspaTransactionHistoryProvider(
            blockchain = blockchain,
            kaspaApiService = createRetrofitInstance(baseUrl = baseUrl).create(KaspaApiService::class.java),
        )
    }

    /**
     * No implementation for now.
     * See [com.tangem.blockchain.transactionhistory.blockchains.koinos.KoinosTransactionHistoryProvider] deprecation doc.
     */
    private fun createKoinosProvider(): TransactionHistoryProvider {
        return DefaultTransactionHistoryProvider
    }

    private fun createSolanaProvider(blockchain: Blockchain, config: BlockchainSdkConfig): TransactionHistoryProvider {
        val rpcClient = createSolanaRpcClient(config)
        return SolanaTransactionHistoryProvider(blockchain = blockchain, rpcClient = rpcClient)
    }

    private fun createSolanaRpcClient(config: BlockchainSdkConfig): SolanaRpcClient {
        val alchemyApiKey = config.alchemyApiKey.orEmpty()
        return SolanaRpcClient(
            baseUrl = "https://solana-mainnet.g.alchemy.com/v2/$alchemyApiKey",
        )
    }

    private fun createBlockBookApiWithNowNodesConfig(
        blockchain: Blockchain,
        config: BlockchainSdkConfig,
    ): BlockBookApi? {
        val nowNodesConfig = createNowNodesConfig(config) ?: return null
        return BlockBookApi(config = nowNodesConfig, blockchain = blockchain)
    }

    private fun createNowNodesConfig(config: BlockchainSdkConfig): NowNodesConfig? {
        return config.nowNodeCredentials?.let(::NowNodesConfig)
    }
}