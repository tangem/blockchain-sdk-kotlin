package com.tangem.blockchain.blockchains.katana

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

internal class KatanaTest {

    @Test
    fun `Katana has correct chain ID`() {
        Truth.assertThat(Chain.entries.find { it.blockchain == Blockchain.Katana }?.id).isEqualTo(747474)
        Truth.assertThat(Chain.entries.find { it.blockchain == Blockchain.KatanaTestnet }?.id).isEqualTo(737373)
        Truth.assertThat(Blockchain.Katana.getChainId()).isEqualTo(747474)
        Truth.assertThat(Blockchain.KatanaTestnet.getChainId()).isEqualTo(737373)
    }

    @Test
    fun `Katana supports EIP-1559`() {
        Truth.assertThat(Blockchain.Katana.isSupportEIP1559).isTrue()
        Truth.assertThat(Blockchain.KatanaTestnet.isSupportEIP1559).isTrue()
    }

    @Test
    fun `Katana is EVM and not UTXO blockchain`() {
        Truth.assertThat(Blockchain.Katana.isEvm()).isTrue()
        Truth.assertThat(Blockchain.KatanaTestnet.isEvm()).isTrue()
        Truth.assertThat(Blockchain.Katana.isUTXO).isFalse()
        Truth.assertThat(Blockchain.KatanaTestnet.isUTXO).isFalse()
    }

    @Test
    fun `Katana supports tokens`() {
        Truth.assertThat(Blockchain.Katana.canHandleTokens()).isTrue()
        Truth.assertThat(Blockchain.KatanaTestnet.canHandleTokens()).isTrue()
    }

    @Test
    fun `Katana has correct decimals currency and name`() {
        Truth.assertThat(Blockchain.Katana.decimals()).isEqualTo(18)
        Truth.assertThat(Blockchain.KatanaTestnet.decimals()).isEqualTo(18)
        Truth.assertThat(Blockchain.Katana.currency).isEqualTo("ETH")
        Truth.assertThat(Blockchain.KatanaTestnet.currency).isEqualTo("ETH")
        Truth.assertThat(Blockchain.Katana.fullName).isEqualTo("Katana")
        Truth.assertThat(Blockchain.KatanaTestnet.fullName).isEqualTo("Katana Testnet")
    }

    @Test
    fun `Katana mainnet is an Ethereum L2 network`() {
        Truth.assertThat(Blockchain.Katana.isL2EthereumNetwork()).isTrue()
        Truth.assertThat(Blockchain.Katana.getCoinName()).isEqualTo("Katana (ETH)")
    }

    @Test
    fun `Katana has correct testnet mapping`() {
        Truth.assertThat(Blockchain.Katana.getTestnetVersion()).isEqualTo(Blockchain.KatanaTestnet)
        Truth.assertThat(Blockchain.KatanaTestnet.getTestnetVersion()).isEqualTo(Blockchain.KatanaTestnet)
        Truth.assertThat(Blockchain.Katana.isTestnet()).isFalse()
        Truth.assertThat(Blockchain.KatanaTestnet.isTestnet()).isTrue()
    }

    @Test
    fun `Katana supports Secp256k1 curve only`() {
        Truth.assertThat(Blockchain.Katana.getSupportedCurves()).containsExactly(EllipticCurve.Secp256k1)
        Truth.assertThat(Blockchain.KatanaTestnet.getSupportedCurves()).containsExactly(EllipticCurve.Secp256k1)
    }

    @Test
    fun `Katana uses Ethereum derivation path in all configs`() {
        val expected = "m/44'/60'/0'/0/0"

        listOf(Blockchain.Katana, Blockchain.KatanaTestnet).forEach { blockchain ->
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
    fun `Katana creates optimistic rollup wallet manager`() {
        listOf(Blockchain.Katana, Blockchain.KatanaTestnet).forEach { blockchain ->
            val walletManager = WalletManagerFactory(
                config = BlockchainSdkConfig(),
                blockchainProviderTypes = mapOf(
                    blockchain to listOf(ProviderType.Public(url = "https://rpc.katana.network/")),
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
    fun `Katana has EVM assets discovery service`() {
        listOf(Blockchain.Katana, Blockchain.KatanaTestnet).forEach { blockchain ->
            val service = AssetsDiscoveryServiceFactory(
                config = BlockchainSdkConfig(),
                providerTypes = mapOf(
                    blockchain to listOf(ProviderType.Public(url = "https://rpc.katana.network/")),
                ),
            ).create(blockchain)

            Truth.assertThat(service).isNotEqualTo(DefaultAssetsDiscoveryService)
        }
    }

    private companion object {
        const val TEST_PUBLIC_KEY = "040876BDEC26B89BD2159A668B9AF3D9FE86370F318717C92B8D6C1186FB3648C32A5F9321" +
            "998CC2D042901C91D40601E79A641E1CBCEBE7A2358BE6054E1B6E5D"
    }
}