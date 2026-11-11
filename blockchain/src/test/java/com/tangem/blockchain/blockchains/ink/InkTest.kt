package com.tangem.blockchain.blockchains.ink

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

internal class InkTest {

    @Test
    fun `Ink has correct chain ID`() {
        Truth.assertThat(Chain.entries.find { it.blockchain == Blockchain.Ink }?.id).isEqualTo(57073)
        Truth.assertThat(Chain.entries.find { it.blockchain == Blockchain.InkTestnet }?.id).isEqualTo(763373)
        Truth.assertThat(Blockchain.Ink.getChainId()).isEqualTo(57073)
        Truth.assertThat(Blockchain.InkTestnet.getChainId()).isEqualTo(763373)
    }

    @Test
    fun `Ink supports EIP-1559`() {
        Truth.assertThat(Blockchain.Ink.isSupportEIP1559).isTrue()
        Truth.assertThat(Blockchain.InkTestnet.isSupportEIP1559).isTrue()
    }

    @Test
    fun `Ink is EVM and not UTXO blockchain`() {
        Truth.assertThat(Blockchain.Ink.isEvm()).isTrue()
        Truth.assertThat(Blockchain.InkTestnet.isEvm()).isTrue()
        Truth.assertThat(Blockchain.Ink.isUTXO).isFalse()
        Truth.assertThat(Blockchain.InkTestnet.isUTXO).isFalse()
    }

    @Test
    fun `Ink mainnet is an Ethereum L2 network`() {
        Truth.assertThat(Blockchain.Ink.isL2EthereumNetwork()).isTrue()
    }

    @Test
    fun `Ink has correct decimals currency and name`() {
        Truth.assertThat(Blockchain.Ink.decimals()).isEqualTo(18)
        Truth.assertThat(Blockchain.InkTestnet.decimals()).isEqualTo(18)
        Truth.assertThat(Blockchain.Ink.currency).isEqualTo("ETH")
        Truth.assertThat(Blockchain.InkTestnet.currency).isEqualTo("ETH")
        Truth.assertThat(Blockchain.Ink.fullName).isEqualTo("Ink")
        Truth.assertThat(Blockchain.InkTestnet.fullName).isEqualTo("Ink Testnet")
        Truth.assertThat(Blockchain.Ink.id).isEqualTo("ink")
        Truth.assertThat(Blockchain.InkTestnet.id).isEqualTo("ink/test")
    }

    @Test
    fun `Ink has correct testnet mapping`() {
        Truth.assertThat(Blockchain.Ink.getTestnetVersion()).isEqualTo(Blockchain.InkTestnet)
        Truth.assertThat(Blockchain.InkTestnet.getTestnetVersion()).isEqualTo(Blockchain.InkTestnet)
        Truth.assertThat(Blockchain.Ink.isTestnet()).isFalse()
        Truth.assertThat(Blockchain.InkTestnet.isTestnet()).isTrue()
    }

    @Test
    fun `Ink supports Secp256k1 curve only`() {
        Truth.assertThat(Blockchain.Ink.getSupportedCurves()).containsExactly(EllipticCurve.Secp256k1)
        Truth.assertThat(Blockchain.InkTestnet.getSupportedCurves()).containsExactly(EllipticCurve.Secp256k1)
    }

    @Test
    fun `Ink uses Ethereum derivation path in all configs`() {
        val expected = "m/44'/60'/0'/0/0"

        listOf(Blockchain.Ink, Blockchain.InkTestnet).forEach { blockchain ->
            Truth.assertThat(
                DerivationConfigV1.derivations(blockchain)[AddressType.Default]?.rawPath,
            ).isEqualTo(expected)
            Truth.assertThat(
                DerivationConfigV2.derivations(blockchain)[AddressType.Default]?.rawPath,
            ).isEqualTo(expected)
            Truth.assertThat(
                DerivationConfigV3.derivations(blockchain)[AddressType.Default]?.rawPath,
            ).isEqualTo(expected)
        }
    }

    @Test
    fun `Ink creates optimistic rollup wallet manager`() {
        listOf(Blockchain.Ink, Blockchain.InkTestnet).forEach { blockchain ->
            val walletManager = WalletManagerFactory(
                config = BlockchainSdkConfig(),
                blockchainProviderTypes = mapOf(
                    blockchain to listOf(ProviderType.Public(url = MAINNET_RPC_URL)),
                ),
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
    }

    @Test
    fun `Ink has EVM assets discovery service`() {
        listOf(Blockchain.Ink, Blockchain.InkTestnet).forEach { blockchain ->
            val service = AssetsDiscoveryServiceFactory(
                config = BlockchainSdkConfig(),
                providerTypes = mapOf(
                    blockchain to listOf(ProviderType.Public(url = MAINNET_RPC_URL)),
                ),
            ).create(blockchain)

            Truth.assertThat(service).isNotEqualTo(DefaultAssetsDiscoveryService)
        }
    }

    private companion object {
        const val MAINNET_RPC_URL = "https://rpc-gel.inkonchain.com/"
        const val TEST_PUBLIC_KEY = "040876BDEC26B89BD2159A668B9AF3D9FE86370F318717C92B8D6C1186FB3648C32A5F9321" +
            "998CC2D042901C91D40601E79A641E1CBCEBE7A2358BE6054E1B6E5D"
    }
}