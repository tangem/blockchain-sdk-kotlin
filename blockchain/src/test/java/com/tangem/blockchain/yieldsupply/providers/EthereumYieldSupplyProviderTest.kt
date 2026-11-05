package com.tangem.blockchain.yieldsupply.providers

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.network.EthCallObject
import com.tangem.blockchain.blockchains.ethereum.network.EthGetStorageAtData
import com.tangem.blockchain.blockchains.ethereum.network.EthereumJsonRpcProvider
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainFeatureToggles
import com.tangem.blockchain.common.BlockchainSdkConfig
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.JsonRPCResponse
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.datastorage.BlockchainDataStorage
import com.tangem.blockchain.common.datastorage.implementations.AdvancedDataStorage
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.network.MultiNetworkProvider
import com.tangem.blockchain.network.ProviderResult
import com.tangem.blockchain.yieldsupply.YieldSupplyProviderType
import com.tangem.blockchain.yieldsupply.addressfactory.YieldSupplyContractAddressFactory
import com.tangem.blockchain.yieldsupply.addressfactory.YieldSupplyContractAddresses
import android.util.Log
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

internal class EthereumYieldSupplyProviderTest {

    private val blockchainDataStorage = mockk<BlockchainDataStorage>(relaxed = true)
    private val dataStorage = AdvancedDataStorage(blockchainDataStorage)
    private val networkProvider = mockk<MultiNetworkProvider<EthereumJsonRpcProvider>>(relaxed = true)
    private val jsonRpcProvider = mockk<EthereumJsonRpcProvider>(relaxed = true) {
        every { baseUrl } returns "https://polygon.example.com"
    }
    private val contractAddressFactory = mockk<YieldSupplyContractAddressFactory>(relaxed = true)
    private val wallet = mockk<Wallet>(relaxed = true) {
        every { blockchain } returns Blockchain.Polygon
        every { address } returns USER_ADDRESS
    }

    private val provider = EthereumYieldSupplyProvider(
        multiJsonRpcProvider = networkProvider,
        wallet = wallet,
        contractAddressFactory = contractAddressFactory,
        dataStorage = dataStorage,
    )

    @Before
    fun setUp() {
        DepsContainer.onInit(
            config = mockk<BlockchainSdkConfig>(relaxed = true),
            featureToggles = BlockchainFeatureToggles(
                isYieldSupplyEnabled = true,
                isYieldModeSwapEnabled = true,
            ),
        )
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
    }

    // --- checkModuleVersionStatus ---

    @Test
    fun `checkModuleVersionStatus returns NotDeployed when latestImplementationAddress is null`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = null)

        val status = provider.checkModuleVersionStatus()

        assertThat(status).isEqualTo(YieldModuleVersionStatus.NotDeployed)
        // No RPC call should have been attempted
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        }
    }

    @Test
    fun `checkModuleVersionStatus returns NotDeployed when yield module address is ZERO`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        // Module factory call returns 32-byte zero word → yieldModuleAddress resolves to ZERO_ADDRESS
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(answer(ZERO_PADDED_32))

        val status = provider.checkModuleVersionStatus()

        assertThat(status).isEqualTo(YieldModuleVersionStatus.NotDeployed)
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        }
    }

    @Test
    fun `checkModuleVersionStatus returns UpToDate when stored implementation matches latest known`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        // dataStorage is consulted twice: once inside getYieldModuleAddress (for cached module addr)
        // and once at step 1 of checkModuleVersionStatus (for cached implementation addr).
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = LATEST_IMPL)

        val status = provider.checkModuleVersionStatus()

        assertThat(status).isEqualTo(YieldModuleVersionStatus.UpToDate)
        // Short-circuit — no storage slot read
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        }
    }

    @Test
    fun `checkModuleVersionStatus returns UpgradeAvailable when factory exposes the latest implementation`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(stringResponse(LATEST_IMPL_RAW))

        val status = provider.checkModuleVersionStatus()

        assertThat(status).isEqualTo(
            YieldModuleVersionStatus.UpgradeAvailable(
                currentImplementation = OUTDATED_IMPL,
                latestImplementation = LATEST_IMPL,
            ),
        )
    }

    @Test
    fun `checkModuleVersionStatus returns UpgradeUnavailable when factory implementation differs from latest`() =
        runTest {
            every {
                contractAddressFactory.getYieldSupplyContractAddresses()
            } returns addresses(latestImplementationAddress = LATEST_IMPL)
            coEvery {
                blockchainDataStorage.getOrNull(any())
            } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
            coEvery {
                networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
            } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
            // factory returns a third address — neither current nor latest-known
            coEvery {
                networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
            } returns Result.Success(stringResponse(UNKNOWN_IMPL_RAW))

            val status = provider.checkModuleVersionStatus()

            assertThat(status).isEqualTo(
                YieldModuleVersionStatus.UpgradeUnavailable(currentImplementation = OUTDATED_IMPL),
            )
        }

    @Test
    fun `checkModuleVersionStatus returns UpgradeUnavailable when factory call fails`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } throws RuntimeException("rpc down")

        val status = provider.checkModuleVersionStatus()

        assertThat(status).isEqualTo(
            YieldModuleVersionStatus.UpgradeUnavailable(currentImplementation = OUTDATED_IMPL),
        )
    }

    @Test
    fun `checkModuleVersionStatus returns Indeterminate when eth_getStorageAt fails for a deployed module`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        } throws RuntimeException("rpc down")

        val status = provider.checkModuleVersionStatus()

        // Type alone is not enough — downstream `wrapWithUpgradeIfNeeded` throws using `reason`,
        // and the UI surfaces it; if reason is empty or wrong, the user gets a useless error.
        assertThat(status).isInstanceOf(YieldModuleVersionStatus.Indeterminate::class.java)
        val indeterminate = status as YieldModuleVersionStatus.Indeterminate
        assertThat(indeterminate.reason).contains("implementation slot")
        assertThat(indeterminate.reason).contains("rpc down")
    }

    @Test
    fun `checkModuleVersionStatus returns UpgradeUnavailable when module's own factory does not authorize latest`() =
        runTest {
            every {
                contractAddressFactory.getYieldSupplyContractAddresses()
            } returns addresses(latestImplementationAddress = LATEST_IMPL)
            coEvery {
                blockchainDataStorage.getOrNull(any())
            } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
            coEvery {
                networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
            } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
            // `module.factory()` resolves to the module's OWN (older-generation) factory, which differs
            // from the currently configured one.
            coEvery {
                networkProvider.performRequest(
                    EthereumJsonRpcProvider::call,
                    match<EthCallObject> { it.to.equals(YIELD_MODULE, ignoreCase = true) },
                )
            } returns Result.Success(stringResponse(BOUND_FACTORY_RAW))
            // That bound factory authorizes only the OUTDATED implementation, not the configured latest —
            // so an `upgradeToAndCall(latest)` would revert on-chain with `UnauthorizedImplementation()`.
            coEvery {
                networkProvider.performRequest(
                    EthereumJsonRpcProvider::call,
                    match<EthCallObject> { it.to.equals(BOUND_FACTORY, ignoreCase = true) },
                )
            } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))

            val status = provider.checkModuleVersionStatus()

            assertThat(status).isEqualTo(
                YieldModuleVersionStatus.UpgradeUnavailable(currentImplementation = OUTDATED_IMPL),
            )
            // The implementation() lookup must target the module's OWN factory, never the configured one.
            coVerify(exactly = 0) {
                networkProvider.performRequest(
                    EthereumJsonRpcProvider::call,
                    match<EthCallObject> { it.to.equals(FACTORY, ignoreCase = true) },
                )
            }
        }

    @Test
    fun `checkModuleVersionStatus returns UpgradeAvailable when module's own factory authorizes latest`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
        // `module.factory()` matches the configured factory…
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(YIELD_MODULE, ignoreCase = true) },
            )
        } returns Result.Success(stringResponse(FACTORY_RAW))
        // …and that factory exposes the latest implementation.
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(FACTORY, ignoreCase = true) },
            )
        } returns Result.Success(stringResponse(LATEST_IMPL_RAW))

        val status = provider.checkModuleVersionStatus()

        assertThat(status).isEqualTo(
            YieldModuleVersionStatus.UpgradeAvailable(
                currentImplementation = OUTDATED_IMPL,
                latestImplementation = LATEST_IMPL,
            ),
        )
    }

    // --- isAtLeastV2 ---

    @Test
    fun `isAtLeastV2 returns true when the module is up to date`() {
        assertThat(provider.isAtLeastV2(YieldModuleVersionStatus.UpToDate)).isTrue()
    }

    @Test
    fun `isAtLeastV2 returns true for a V2 module the factory can't upgrade to the latest V3`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        every {
            contractAddressFactory.getV2OrLaterImplementationAddresses()
        } returns setOf(OUTDATED_IMPL.uppercase().replace("0X", "0x"), LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = null)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
        // The factory still deploys the module's own implementation
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))

        assertThat(provider.isAtLeastV2(provider.checkModuleVersionStatus())).isTrue()
    }

    @Test
    fun `isAtLeastV2 returns false for a pre-V2 module the factory can't upgrade`() {
        every { contractAddressFactory.getV2OrLaterImplementationAddresses() } returns setOf(LATEST_IMPL)

        val status = YieldModuleVersionStatus.UpgradeUnavailable(currentImplementation = OUTDATED_IMPL)

        assertThat(provider.isAtLeastV2(status)).isFalse()
    }

    @Test
    fun `isAtLeastV2 returns false when the module needs an upgrade first`() {
        every { contractAddressFactory.getV2OrLaterImplementationAddresses() } returns setOf(OUTDATED_IMPL, LATEST_IMPL)

        val status = YieldModuleVersionStatus.UpgradeAvailable(
            currentImplementation = OUTDATED_IMPL,
            latestImplementation = LATEST_IMPL,
        )

        assertThat(provider.isAtLeastV2(status)).isFalse()
    }

    @Test
    fun `isAtLeastV2 returns false when the module version can't be read`() {
        assertThat(provider.isAtLeastV2(YieldModuleVersionStatus.Indeterminate(reason = "rpc down"))).isFalse()
    }

    @Test
    fun `isAtLeastV2 returns false when the module is not deployed`() {
        assertThat(provider.isAtLeastV2(YieldModuleVersionStatus.NotDeployed)).isFalse()
    }

    // --- getYieldModuleAddress cache invalidation (factory binding) ---

    @Test
    fun `getYieldModuleAddress returns cached address without recompute when cached factory matches`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, factoryAddress = FACTORY)

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(YIELD_MODULE)
        // Cache hit — the factory is not queried to re-derive the module address
        coVerify(exactly = 0) {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        }
    }

    @Test
    fun `getYieldModuleAddress recomputes from configured factory when cached factory differs`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        // Cached address was produced by an older-generation factory (BOUND_FACTORY) — it now points
        // at a dead, wrong-generation module and must not be reused.
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, factoryAddress = BOUND_FACTORY)
        coEvery {
            networkProvider.performRequestOnEachHost(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(FACTORY, ignoreCase = true) },
            )
        } returns listOf(answer(NEW_MODULE_RAW), answer(NEW_MODULE_RAW))

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(NEW_MODULE)
        // The freshly derived module is re-cached together with the factory that produced it
        coVerify {
            blockchainDataStorage.store(
                any(),
                match { it.contains(NEW_MODULE, ignoreCase = true) && it.contains(FACTORY, ignoreCase = true) },
            )
        }
    }

    @Test
    fun `getYieldModuleAddress recomputes when cached entry has no factory (legacy entry)`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        // Legacy entry written before factoryAddress existed → treated as a miss
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, factoryAddress = null)
        coEvery {
            networkProvider.performRequestOnEachHost(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(FACTORY, ignoreCase = true) },
            )
        } returns listOf(answer(NEW_MODULE_RAW), answer(NEW_MODULE_RAW))

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(NEW_MODULE)
    }

    // --- yield module address consensus across providers ([REDACTED_TASK_KEY]) ---

    @Test
    fun `getYieldModuleAddress resolves through all providers instead of the failover one`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            answer(NEW_MODULE_RAW),
            answer(NEW_MODULE_RAW),
            answer(NEW_MODULE_RAW),
        )

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(NEW_MODULE)
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        }
    }

    @Test
    fun `getYieldModuleAddress fails and caches nothing when providers disagree`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            answer(NEW_MODULE_RAW),
            answer(HOSTILE_MODULE_RAW),
        )

        val error = errorOf { provider.getYieldModuleAddress() }

        assertThat(error).isInstanceOf(BlockchainSdkError.Ethereum.YieldModuleAddressMismatch::class.java)
        val mismatch = requireNotNull(error) as BlockchainSdkError.Ethereum.YieldModuleAddressMismatch
        assertThat(mismatch.addresses).containsExactly(NEW_MODULE, HOSTILE_MODULE)
        coVerify(exactly = 0) { blockchainDataStorage.store(any(), any()) }
    }

    @Test
    fun `getYieldModuleAddress ignores failed providers and zero answers`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            failedAnswer("rpc down"),
            answer(ZERO_PADDED_32),
            answer(NEW_MODULE_RAW),
            answer(NEW_MODULE_RAW),
        )

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(NEW_MODULE)
    }

    @Test
    fun `getYieldModuleAddress returns ZERO when no provider answered`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            failedAnswer("rpc down"),
            answer(ZERO_PADDED_32),
        )

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(EthereumUtils.ZERO_ADDRESS)
        coVerify(exactly = 0) { blockchainDataStorage.store(any(), any()) }
    }

    @Test
    fun `calculateYieldModuleAddress accepts an address two providers confirmed`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            failedAnswer("rpc down"),
            answer(NEW_MODULE_RAW),
            answer(NEW_MODULE_RAW),
        )

        val result = provider.calculateYieldModuleAddress()

        assertThat(result).isEqualTo(NEW_MODULE)
    }

    @Test
    fun `calculateYieldModuleAddress fails when only one provider answered`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            failedAnswer("rpc down"),
            answer(NEW_MODULE_RAW),
        )

        val error = errorOf { provider.calculateYieldModuleAddress() }

        assertThat(error).isInstanceOf(BlockchainSdkError.Ethereum.YieldModuleAddressUnavailable::class.java)
    }

    @Test
    fun `getYieldModuleAddress returns ZERO when only one provider answered`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            failedAnswer("rpc down"),
            answer(NEW_MODULE_RAW),
        )

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(EthereumUtils.ZERO_ADDRESS)
        coVerify(exactly = 0) { blockchainDataStorage.store(any(), any()) }
    }

    @Test
    fun `a zero answer does not corroborate a real address`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            answer(ZERO_PADDED_32),
            answer(NEW_MODULE_RAW),
        )

        val result = provider.getYieldModuleAddress()

        assertThat(result).isEqualTo(EthereumUtils.ZERO_ADDRESS)
    }

    @Test
    fun `calculateYieldModuleAddress fails when providers disagree`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            answer(NEW_MODULE_RAW),
            answer(HOSTILE_MODULE_RAW),
        )

        val error = errorOf { provider.calculateYieldModuleAddress() }

        assertThat(error).isInstanceOf(BlockchainSdkError.Ethereum.YieldModuleAddressMismatch::class.java)
    }

    @Test
    fun `calculateYieldModuleAddress fails when no provider answered`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(failedAnswer("rpc down"))

        val error = errorOf { provider.calculateYieldModuleAddress() }

        assertThat(error).isInstanceOf(BlockchainSdkError.Ethereum.YieldModuleAddressUnavailable::class.java)
    }

    @Test
    fun `yield module address answers are compared case-insensitively`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(
            answer(MIXED_CASE_MODULE_RAW),
            answer(MIXED_CASE_MODULE_RAW.lowercase()),
        )

        val result = provider.calculateYieldModuleAddress()

        assertThat(result).ignoringCase().isEqualTo(MIXED_CASE_MODULE)
    }

    // --- Lending on Aave reads ---

    @Test
    fun `getWrappedNative reads wrappedNative from the latest implementation`() = runTest {
        givenOutdatedModule()
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0xeb6d3a11"),
            )
        } returns Result.Success(stringResponse(WETH_RAW))

        assertThat(provider.getWrappedNative()).isEqualTo(WETH)
        coVerify(exactly = 0) {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(YIELD_MODULE, ignoreCase = true) },
            )
        }
    }

    @Test
    fun `getAavePoolAddress reads pool from the latest implementation`() = runTest {
        givenOutdatedModule()
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0x16f0115b"),
            )
        } returns Result.Success(stringResponse(POOL_RAW))

        assertThat(provider.getAavePoolAddress()).isEqualTo(POOL)
    }

    @Test
    fun `implementation reads are cached`() = runTest {
        givenNotDeployedModule()
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0xeb6d3a11"),
            )
        } returns Result.Success(stringResponse(WETH_RAW))
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0x16f0115b"),
            )
        } returns Result.Success(stringResponse(POOL_RAW))

        repeat(times = 2) {
            assertThat(provider.getWrappedNative()).isEqualTo(WETH)
            assertThat(provider.getAavePoolAddress()).isEqualTo(POOL)
        }

        coVerify(exactly = 1) {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0xeb6d3a11"),
            )
        }
        coVerify(exactly = 1) {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0x16f0115b"),
            )
        }
    }

    @Test
    fun `a failed implementation read is not cached`() = runTest {
        givenNotDeployedModule()
        val request = EthCallObject(to = LATEST_IMPL, data = "0xeb6d3a11")
        coEvery { networkProvider.performRequest(EthereumJsonRpcProvider::call, request) } returns
            Result.Failure(BlockchainSdkError.CustomError("rpc down"))

        assertThat(errorOf { provider.getWrappedNative() }).isInstanceOf(BlockchainSdkError::class.java)

        coEvery { networkProvider.performRequest(EthereumJsonRpcProvider::call, request) } returns
            Result.Success(stringResponse(WETH_RAW))

        assertThat(provider.getWrappedNative()).isEqualTo(WETH)
    }

    @Test
    fun `implementation reads fail when there is no latest implementation`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = null)

        val unsupported = BlockchainSdkError.UnsupportedOperation::class.java
        assertThat(errorOf { provider.getWrappedNative() }).isInstanceOf(unsupported)
        assertThat(errorOf { provider.getAavePoolAddress() }).isInstanceOf(unsupported)
    }

    @Test
    fun `getWrappedNative fails on a malformed address`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(stringResponse("0x"))

        assertThat(errorOf { provider.getWrappedNative() }).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `getWrappedNative keeps leading zero bytes of the address`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(stringResponse("0x0000000000000000000000000000ab00000000000000000000000000000000ab"))

        assertThat(provider.getWrappedNative()).isEqualTo("0x0000ab00000000000000000000000000000000ab")
    }

    @Test
    fun `getWrappedNative fails when the upper 12 bytes are not zero`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(stringResponse("0x000000000000000000000001c02aaa39b223fe8d0a0e5c4f27ead9083c756cc2"))

        assertThat(errorOf { provider.getWrappedNative() }).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `isEntrySuspended decodes the ABI bool strictly`() = runTest {
        givenDeployedModule()

        coEvery { networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST) } returns
            Result.Success(stringResponse(ABI_TRUE))
        assertThat(provider.isEntrySuspended(WETH)).isTrue()

        coEvery { networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST) } returns
            Result.Success(stringResponse(ZERO_PADDED_32))
        assertThat(provider.isEntrySuspended(WETH)).isFalse()

        coEvery { networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST) } returns
            Result.Success(stringResponse("0x0000000000000000000000000000000000000000000000000000000000000011"))
        assertThat(errorOf { provider.isEntrySuspended(WETH) }).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `isEntrySuspended propagates an RPC failure`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Failure(BlockchainSdkError.CustomError("rpc down"))

        assertThat(errorOf { provider.isEntrySuspended(WETH) }).isInstanceOf(BlockchainSdkError::class.java)
    }

    @Test
    fun `isEntrySuspended is false when the module is not deployed`() = runTest {
        givenNotDeployedModule()

        assertThat(provider.isEntrySuspended(WETH)).isFalse()
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        }
    }

    @Test
    fun `isEntrySuspended is false when the latest implementation has no entry suspension`() = runTest {
        // V3 toggle off: V2 is the latest implementation, so the module is up to date but has no getter
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST)
        } returns Result.Success(revertResponse())

        assertThat(provider.isEntrySuspended(WETH)).isFalse()
    }

    @Test
    fun `isEntrySuspended fails when the module lookup fails without a cached module`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(failedAnswer("rpc down"), failedAnswer("rpc down"))

        val error = errorOf { provider.isEntrySuspended(WETH) }

        assertThat(error).isInstanceOf(BlockchainSdkError.Ethereum.YieldModuleAddressUnavailable::class.java)
    }

    @Test
    fun `isEntrySuspended fails when one provider reports a module the others do not confirm`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(answer(ZERO_PADDED_32), answer(NEW_MODULE_RAW), failedAnswer("rpc down"))

        val error = errorOf { provider.isEntrySuspended(WETH) }

        assertThat(error).isInstanceOf(BlockchainSdkError.Ethereum.YieldModuleAddressUnavailable::class.java)
    }

    @Test
    fun `isEntrySuspended rejects a signed ABI word`() = runTest {
        givenDeployedModule()
        coEvery { networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST) } returns
            Result.Success(stringResponse("0x+" + "0".repeat(63)))

        assertThat(errorOf { provider.isEntrySuspended(WETH) }).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `isEntrySuspended is false when an outdated module has no entry suspension`() = runTest {
        givenOutdatedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST)
        } returns Result.Success(revertResponse())

        assertThat(provider.isEntrySuspended(WETH)).isFalse()
    }

    @Test
    fun `isEntrySuspended reads an outdated module that has entry suspension`() = runTest {
        givenOutdatedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST)
        } returns Result.Success(stringResponse(ABI_TRUE))

        assertThat(provider.isEntrySuspended(WETH)).isTrue()
    }

    @Test
    fun `isEntrySuspended propagates an RPC failure of an outdated module`() = runTest {
        givenOutdatedModule()
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, ENTRY_SUSPENDED_REQUEST)
        } returns Result.Failure(BlockchainSdkError.CustomError("rpc down"))

        assertThat(errorOf { provider.isEntrySuspended(WETH) }).isInstanceOf(BlockchainSdkError::class.java)
    }

    @Test
    fun `getVirtualUnderlyingBalance reads the pool from the implementation and the balance from the pool`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0x16f0115b"),
            )
        } returns Result.Success(stringResponse(POOL_RAW))
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(
                    to = POOL,
                    data = "0x6fb07f96000000000000000000000000c02aaa39b223fe8d0a0e5c4f27ead9083c756cc2",
                ),
            )
        } returns Result.Success(
            // 1.5 * 10^18
            stringResponse("0x00000000000000000000000000000000000000000000000014d1120d7b160000"),
        )

        val balance = provider.getVirtualUnderlyingBalance(tokenContractAddress = WETH, decimals = 18)

        assertThat(balance).isEqualToIgnoringScale(BigDecimal("1.5"))
    }

    @Test
    fun `getVirtualUnderlyingBalance rejects a signed balance`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0x16f0115b"),
            )
        } returns Result.Success(stringResponse(POOL_RAW))
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, match<EthCallObject> { it.to == POOL })
        } returns Result.Success(stringResponse("0x-" + "1".repeat(63)))

        val error = errorOf { provider.getVirtualUnderlyingBalance(tokenContractAddress = WETH, decimals = 18) }

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `getVirtualUnderlyingBalance fails on a malformed balance`() = runTest {
        givenDeployedModule()
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                EthCallObject(to = LATEST_IMPL, data = "0x16f0115b"),
            )
        } returns Result.Success(stringResponse(POOL_RAW))
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, match<EthCallObject> { it.to == POOL })
        } returns Result.Success(stringResponse("0x"))

        val error = errorOf { provider.getVirtualUnderlyingBalance(tokenContractAddress = WETH, decimals = 18) }

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
    }

    // --- isSwapSpenderAllowed / isSwapTargetAllowed (strict ABI bool decoding) ---

    @Test
    fun `isSwapSpenderAllowed returns true only for ABI true (0x000…001)`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(
            stringResponse("0x0000000000000000000000000000000000000000000000000000000000000001"),
        )

        val allowed = provider.isSwapSpenderAllowed("0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef")

        assertThat(allowed).isTrue()
    }

    @Test
    fun `isSwapSpenderAllowed returns false for ABI false (0x000…000)`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(
            stringResponse("0x0000000000000000000000000000000000000000000000000000000000000000"),
        )

        val allowed = provider.isSwapSpenderAllowed("0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef")

        assertThat(allowed).isFalse()
    }

    @Test
    fun `isSwapSpenderAllowed returns false for non-bool value ending in 1 (regression for endsWith bug)`() = runTest {
        // 0x…11 is decimal 17 — old endsWith("1") incorrectly accepted it as true. Strict decoder rejects.
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns Result.Success(
            stringResponse("0x0000000000000000000000000000000000000000000000000000000000000011"),
        )

        val allowed = provider.isSwapSpenderAllowed("0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef")

        assertThat(allowed).isFalse()
    }

    @Test
    fun `isSwapTargetAllowed returns false when swapExecutionRegistryAddress is null`() = runTest {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns YieldSupplyContractAddresses(
            factoryContractAddress = FACTORY,
            processorContractAddress = PROCESSOR,
            swapExecutionRegistryAddress = null,
            latestImplementationAddress = LATEST_IMPL,
            providerType = YieldSupplyProviderType.AaveV3,
        )

        val allowed = provider.isSwapTargetAllowed("0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef")

        assertThat(allowed).isFalse()
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        }
    }

    @Test
    fun `isSwapSpenderAllowed returns false when toggle is off`() = runTest {
        DepsContainer.onInit(
            config = mockk<BlockchainSdkConfig>(relaxed = true),
            featureToggles = BlockchainFeatureToggles(
                isYieldSupplyEnabled = true,
                isYieldModeSwapEnabled = false,
            ),
        )

        val allowed = provider.isSwapSpenderAllowed("0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef")

        assertThat(allowed).isFalse()
        coVerify(exactly = 0) {
            networkProvider.performRequest(EthereumJsonRpcProvider::call, any<EthCallObject>())
        }
    }

    // --- helpers ---

    private fun answer(rawResponse: String) = asAnswer(Result.Success(stringResponse(rawResponse)))

    private fun failedAnswer(message: String) = asAnswer(Result.Failure(BlockchainSdkError.CustomError(message)))

    private fun asAnswer(result: Result<JsonRPCResponse>) = ProviderResult(
        provider = jsonRpcProvider,
        result = result,
    )

    private suspend fun errorOf(block: suspend () -> Any?): Throwable? = try {
        block()
        null
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        e
    }

    private fun addresses(latestImplementationAddress: String?) = YieldSupplyContractAddresses(
        factoryContractAddress = FACTORY,
        processorContractAddress = PROCESSOR,
        swapExecutionRegistryAddress = REGISTRY,
        latestImplementationAddress = latestImplementationAddress,
        providerType = YieldSupplyProviderType.AaveV3,
    )

    // factoryAddress defaults to the configured FACTORY so that, unless a test says otherwise, a
    // cached entry is a valid cache hit (the module address is honored without recompute).
    private fun yieldSupplyModuleJson(
        yieldContractAddress: String? = null,
        implementationAddress: String? = null,
        factoryAddress: String? = FACTORY,
    ): String {
        val parts = mutableListOf<String>()
        if (yieldContractAddress != null) parts += "\"contractAddress\":\"$yieldContractAddress\""
        if (implementationAddress != null) parts += "\"implementationAddress\":\"$implementationAddress\""
        if (factoryAddress != null) parts += "\"factoryAddress\":\"$factoryAddress\""
        return "{${parts.joinToString(",")}}"
    }

    private fun givenDeployedModule() {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = LATEST_IMPL)
    }

    private fun givenNotDeployedModule() {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery { blockchainDataStorage.getOrNull(any()) } returns null
        coEvery {
            networkProvider.performRequestOnEachHost(EthereumJsonRpcProvider::call, any<EthCallObject>())
        } returns listOf(answer(ZERO_PADDED_32))
    }

    /** A module on an older implementation whose own factory authorizes the latest one. */
    private fun givenOutdatedModule() {
        every {
            contractAddressFactory.getYieldSupplyContractAddresses()
        } returns addresses(latestImplementationAddress = LATEST_IMPL)
        coEvery {
            blockchainDataStorage.getOrNull(any())
        } returns yieldSupplyModuleJson(yieldContractAddress = YIELD_MODULE, implementationAddress = OUTDATED_IMPL)
        coEvery {
            networkProvider.performRequest(EthereumJsonRpcProvider::getStorageAt, any<EthGetStorageAtData>())
        } returns Result.Success(stringResponse(OUTDATED_IMPL_RAW))
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(YIELD_MODULE, ignoreCase = true) },
            )
        } returns Result.Success(stringResponse(FACTORY_RAW))
        coEvery {
            networkProvider.performRequest(
                EthereumJsonRpcProvider::call,
                match<EthCallObject> { it.to.equals(FACTORY, ignoreCase = true) },
            )
        } returns Result.Success(stringResponse(LATEST_IMPL_RAW))
    }

    private fun revertResponse(): JsonRPCResponse = JsonRPCResponse(
        id = "1",
        jsonRpc = "2.0",
        result = null,
        error = JsonRPCResponse.Error(code = 3, message = "execution reverted"),
    )

    private fun stringResponse(value: String): JsonRPCResponse = JsonRPCResponse(
        id = "1",
        jsonRpc = "2.0",
        result = value,
        error = null,
    )

    private companion object {
        const val USER_ADDRESS = "0x1111111111111111111111111111111111111111"
        const val YIELD_MODULE = "0x2222222222222222222222222222222222222222"
        const val FACTORY = "0x3333333333333333333333333333333333333333"
        const val PROCESSOR = "0x4444444444444444444444444444444444444444"
        const val REGISTRY = "0x5555555555555555555555555555555555555555"

        const val LATEST_IMPL = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val OUTDATED_IMPL = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

        // Module's own (older-generation) factory, distinct from the configured FACTORY
        const val BOUND_FACTORY = "0x6666666666666666666666666666666666666666"

        // New-generation module address the configured FACTORY derives after a generation switch
        const val NEW_MODULE = "0x7777777777777777777777777777777777777777"
        const val NEW_MODULE_RAW =
            "0x0000000000000000000000007777777777777777777777777777777777777777"

        const val HOSTILE_MODULE = "0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef"
        const val HOSTILE_MODULE_RAW =
            "0x000000000000000000000000deadbeefdeadbeefdeadbeefdeadbeefdeadbeef"

        const val MIXED_CASE_MODULE = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val MIXED_CASE_MODULE_RAW =
            "0x0000000000000000000000005aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"

        // 32-byte ABI-encoded address responses (0x + 24 leading zero hex chars + 40-char address)
        const val LATEST_IMPL_RAW =
            "0x000000000000000000000000aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val OUTDATED_IMPL_RAW =
            "0x000000000000000000000000bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        const val UNKNOWN_IMPL_RAW =
            "0x000000000000000000000000cccccccccccccccccccccccccccccccccccccccc"
        const val FACTORY_RAW =
            "0x0000000000000000000000003333333333333333333333333333333333333333"
        const val BOUND_FACTORY_RAW =
            "0x0000000000000000000000006666666666666666666666666666666666666666"
        const val ZERO_PADDED_32 =
            "0x0000000000000000000000000000000000000000000000000000000000000000"
        const val ABI_TRUE =
            "0x0000000000000000000000000000000000000000000000000000000000000001"

        const val WETH = "0xc02aaa39b223fe8d0a0e5c4f27ead9083c756cc2"
        const val WETH_RAW =
            "0x000000000000000000000000c02aaa39b223fe8d0a0e5c4f27ead9083c756cc2"
        const val POOL = "0x87870bca3f3fd6335c3f4ce8392d69350b4fa4e2"
        const val POOL_RAW =
            "0x00000000000000000000000087870bca3f3fd6335c3f4ce8392d69350b4fa4e2"

        val ENTRY_SUSPENDED_REQUEST = EthCallObject(
            to = YIELD_MODULE,
            data = "0x729b4fc8000000000000000000000000c02aaa39b223fe8d0a0e5c4f27ead9083c756cc2",
        )
    }
}