package com.tangem.blockchain.blockchains.xlayer

import com.google.common.truth.Truth
import com.tangem.blockchain.assetsdiscovery.AssetsDiscoveryServiceFactory
import com.tangem.blockchain.assetsdiscovery.DefaultAssetsDiscoveryService
import com.tangem.blockchain.blockchains.ethereum.Chain
import com.tangem.blockchain.blockchains.ethereum.eip1559.isSupportEIP1559
import com.tangem.blockchain.blockchains.optimism.EthereumOptimisticRollupWalletManager
import com.tangem.blockchain.common.AccountCreator
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainFeatureToggles
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.WalletManagerFactory
import com.tangem.blockchain.common.address.AddressType
import com.tangem.blockchain.common.datastorage.BlockchainDataStorage
import com.tangem.blockchain.common.derivation.DerivationConfigV1
import com.tangem.blockchain.common.derivation.DerivationConfigV2
import com.tangem.blockchain.common.derivation.DerivationConfigV3
import com.tangem.blockchain.common.isUTXO
import com.tangem.blockchain.common.network.providers.ProviderType
import com.tangem.blockchain.extensions.Result
import com.tangem.common.card.EllipticCurve
import com.tangem.common.extensions.hexToBytes
import org.junit.Test

internal class XLayerTest {

    @Test
    fun `XLayer has correct chain ID`() {
        Truth.assertThat(Chain.entries.find { it.blockchain == Blockchain.XLayer }?.id).isEqualTo(196)
        Truth.assertThat(Blockchain.XLayer.getChainId()).isEqualTo(196)
        Truth.assertThat(Chain.entries.find { it.blockchain == Blockchain.XLayerTestnet }?.id).isEqualTo(1952)
        Truth.assertThat(Blockchain.XLayerTestnet.getChainId()).isEqualTo(1952)
    }

    @Test
    fun `XLayer supports EIP-1559`() {
        Truth.assertThat(Blockchain.XLayer.isSupportEIP1559).isTrue()
        Truth.assertThat(Blockchain.XLayerTestnet.isSupportEIP1559).isTrue()
    }

    @Test
    fun `XLayer is EVM and not UTXO blockchain`() {
        Truth.assertThat(Blockchain.XLayer.isEvm()).isTrue()
        Truth.assertThat(Blockchain.XLayer.isUTXO).isFalse()
    }

    @Test
    fun `XLayer supports tokens and is not an Ethereum L2 network`() {
        Truth.assertThat(Blockchain.XLayer.canHandleTokens()).isTrue()
        Truth.assertThat(Blockchain.XLayer.isL2EthereumNetwork()).isFalse()
    }

    @Test
    fun `XLayer has correct decimals currency and name`() {
        Truth.assertThat(Blockchain.XLayer.decimals()).isEqualTo(18)
        Truth.assertThat(Blockchain.XLayer.currency).isEqualTo("OKB")
        Truth.assertThat(Blockchain.XLayer.id).isEqualTo("x-layer")
        Truth.assertThat(Blockchain.XLayer.fullName).isEqualTo("X Layer")
    }

    @Test
    fun `XLayer has correct testnet mapping`() {
        Truth.assertThat(Blockchain.XLayer.getTestnetVersion()).isEqualTo(Blockchain.XLayerTestnet)
        Truth.assertThat(Blockchain.XLayerTestnet.getTestnetVersion()).isEqualTo(Blockchain.XLayerTestnet)
        Truth.assertThat(Blockchain.XLayer.isTestnet()).isFalse()
        Truth.assertThat(Blockchain.XLayerTestnet.isTestnet()).isTrue()
        Truth.assertThat(Blockchain.XLayerTestnet.id).isEqualTo("x-layer/test")
        Truth.assertThat(Blockchain.XLayerTestnet.isEvm()).isTrue()
    }

    @Test
    fun `XLayer supports Secp256k1 curve only`() {
        Truth.assertThat(Blockchain.XLayer.getSupportedCurves()).containsExactly(EllipticCurve.Secp256k1)
    }

    @Test
    fun `XLayer uses Ethereum derivation path in V1 V2 and V3`() {
        listOf(Blockchain.XLayer, Blockchain.XLayerTestnet).forEach { blockchain ->
            listOf(DerivationConfigV1, DerivationConfigV2, DerivationConfigV3).forEach { config ->
                Truth.assertThat(config.derivations(blockchain)[AddressType.Default]?.rawPath)
                    .isEqualTo("m/44'/60'/0'/0/0")
            }
        }
    }

    @Test
    fun `XLayer creates OP Stack rollup wallet manager`() {
        listOf(Blockchain.XLayer, Blockchain.XLayerTestnet).forEach(::assertCreatesRollupWalletManager)
    }

    private fun assertCreatesRollupWalletManager(blockchain: Blockchain) {
        val walletManager = WalletManagerFactory(
            config = BlockchainSdkConfig(),
            blockchainProviderTypes = mapOf(blockchain to listOf(ProviderType.Public(url = MAINNET_URL))),
            blockchainDataStorage = object : BlockchainDataStorage {
                override suspend fun getOrNull(key: String): String? = null
                override suspend fun store(key: String, value: String) = Unit
                override suspend fun remove(key: String) = Unit
            },
            accountCreator = object : AccountCreator {
                override suspend fun createAccount(
                    blockchain: Blockchain,
                    walletPublicKey: ByteArray,
                ): Result<String> = Result.Success("account")
            },
            featureToggles = BlockchainFeatureToggles(isYieldSupplyEnabled = false),
        ).createLegacyWalletManager(
            blockchain = blockchain,
            walletPublicKey = TEST_PUBLIC_KEY.hexToBytes(),
            curve = EllipticCurve.Secp256k1,
        )

        Truth.assertThat(walletManager).isInstanceOf(EthereumOptimisticRollupWalletManager::class.java)
        Truth.assertThat(walletManager?.wallet?.blockchain).isEqualTo(blockchain)
    }

    @Test
    fun `XLayer has EVM assets discovery service`() {
        listOf(Blockchain.XLayer, Blockchain.XLayerTestnet).forEach { blockchain ->
            val service = AssetsDiscoveryServiceFactory(
                config = BlockchainSdkConfig(),
                providerTypes = mapOf(blockchain to listOf(ProviderType.Public(url = MAINNET_URL))),
            ).create(blockchain)

            Truth.assertThat(service).isNotEqualTo(DefaultAssetsDiscoveryService)
        }
    }

    private companion object {
        const val MAINNET_URL = "https://rpc.xlayer.tech/"
        const val TEST_PUBLIC_KEY = "040876BDEC26B89BD2159A668B9AF3D9FE86370F318717C92B8D6C1186FB3648C32A5F9321" +
            "998CC2D042901C91D40601E79A641E1CBCEBE7A2358BE6054E1B6E5D"
    }
}