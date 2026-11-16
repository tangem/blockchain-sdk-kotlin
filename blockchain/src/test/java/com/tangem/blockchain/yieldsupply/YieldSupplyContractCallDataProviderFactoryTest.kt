package com.tangem.blockchain.yieldsupply

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.EthereumTransactionExtras
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionValidator
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.blockchain.yieldsupply.providers.YieldModuleUpgradeUnavailableException
import com.tangem.blockchain.yieldsupply.providers.YieldModuleVersionIndeterminateException
import com.tangem.blockchain.yieldsupply.providers.YieldModuleVersionStatus
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyEnterCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyEnterWithNativeCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyExitNativeCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyUpgradeToAndCallCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyWithdrawCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyWithdrawNativeCallData
import com.tangem.common.extensions.toHexString
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

internal class YieldSupplyContractCallDataProviderFactoryTest {

    private val originalCallData = EthereumYieldSupplyEnterCallData(
        tokenContractAddress = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    )

    @Test
    fun `wrapWithUpgradeIfNeeded returns original call data when module is UpToDate`() {
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
            versionStatus = YieldModuleVersionStatus.UpToDate,
            originalCallData = originalCallData,
        )

        assertThat(result).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `wrapWithUpgradeIfNeeded returns original call data when module is NotDeployed`() {
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
            versionStatus = YieldModuleVersionStatus.NotDeployed,
            originalCallData = originalCallData,
        )

        assertThat(result).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `wrapWithUpgradeIfNeeded wraps call data when module has UpgradeAvailable`() {
        val latestImpl = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
            versionStatus = YieldModuleVersionStatus.UpgradeAvailable(
                currentImplementation = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                latestImplementation = latestImpl,
            ),
            originalCallData = originalCallData,
        )

        assertThat(result).isInstanceOf(EthereumYieldSupplyUpgradeToAndCallCallData::class.java)
        val wrapped = result as EthereumYieldSupplyUpgradeToAndCallCallData
        assertThat(wrapped.newImplementation).isEqualTo(latestImpl)
        assertThat(wrapped.innerCallData).isSameInstanceAs(originalCallData)
        assertThat(wrapped.data.toHexString().lowercase()).startsWith(UPGRADE_TO_AND_CALL_SELECTOR)
    }

    @Test
    fun `wrapWithUpgradeIfNeeded throws YieldModuleUpgradeUnavailableException when upgrade is unavailable`() {
        val exception = assertThrows(YieldModuleUpgradeUnavailableException::class.java) {
            YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
                versionStatus = YieldModuleVersionStatus.UpgradeUnavailable(
                    currentImplementation = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                ),
                originalCallData = originalCallData,
            )
        }

        assertThat(exception.currentImplementation)
            .isEqualTo("0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
    }

    @Test
    fun `wrapWithUpgradeIfNeeded throws YieldModuleVersionIndeterminateException when version is indeterminate`() {
        val exception = assertThrows(YieldModuleVersionIndeterminateException::class.java) {
            YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
                versionStatus = YieldModuleVersionStatus.Indeterminate(reason = "rpc down"),
                originalCallData = originalCallData,
            )
        }

        assertThat(exception.reason).isEqualTo("rpc down")
    }

    @Test
    fun `wrapWithUpgradeIfAvailable wraps call data when module has UpgradeAvailable`() {
        val latestImpl = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfAvailable(
            versionStatus = YieldModuleVersionStatus.UpgradeAvailable(
                currentImplementation = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                latestImplementation = latestImpl,
            ),
            originalCallData = originalCallData,
        )

        assertThat(result).isInstanceOf(EthereumYieldSupplyUpgradeToAndCallCallData::class.java)
        val wrapped = result as EthereumYieldSupplyUpgradeToAndCallCallData
        assertThat(wrapped.newImplementation).isEqualTo(latestImpl)
        assertThat(wrapped.innerCallData).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `wrapWithUpgradeIfAvailable returns original call data for UpToDate`() {
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfAvailable(
            versionStatus = YieldModuleVersionStatus.UpToDate,
            originalCallData = originalCallData,
        )

        assertThat(result).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `wrapWithUpgradeIfAvailable returns original call data for NotDeployed`() {
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfAvailable(
            versionStatus = YieldModuleVersionStatus.NotDeployed,
            originalCallData = originalCallData,
        )

        assertThat(result).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `wrapWithUpgradeIfAvailable returns original call data for UpgradeUnavailable`() {
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfAvailable(
            versionStatus = YieldModuleVersionStatus.UpgradeUnavailable(
                currentImplementation = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            ),
            originalCallData = originalCallData,
        )

        assertThat(result).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `wrapWithUpgradeIfAvailable returns original call data for Indeterminate`() {
        val result = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfAvailable(
            versionStatus = YieldModuleVersionStatus.Indeterminate(reason = "rpc down"),
            originalCallData = originalCallData,
        )

        assertThat(result).isSameInstanceAs(originalCallData)
    }

    @Test
    fun `getWithdrawCallData returns withdraw call data`() {
        val amount = Amount(
            token = Token(
                symbol = "USDC",
                contractAddress = "0x1234567890abcdef1234567890abcdef12345678",
                decimals = 6,
            ),
            value = BigDecimal("0.01"),
        )
        val callData = YieldSupplyContractCallDataProviderFactory.getWithdrawCallData(
            tokenContractAddress = "0x1234567890abcdef1234567890abcdef12345678",
            amount = amount,
        )
        assertThat(callData).isInstanceOf(EthereumYieldSupplyWithdrawCallData::class.java)
        assertThat(callData.methodId).isEqualTo("0xf3fef3a3")
    }

    @Test
    fun `native call data factories return Yield Module V3 native calls`() {
        val amount = Amount(value = BigDecimal("0.5"), blockchain = Blockchain.Ethereum)

        assertThat(YieldSupplyContractCallDataProviderFactory.getEnterWithNativeCallData())
            .isSameInstanceAs(EthereumYieldSupplyEnterWithNativeCallData)
        assertThat(YieldSupplyContractCallDataProviderFactory.getExitNativeCallData())
            .isSameInstanceAs(EthereumYieldSupplyExitNativeCallData)
        val withdraw = YieldSupplyContractCallDataProviderFactory.getWithdrawNativeCallData(amount)
        assertThat(withdraw).isInstanceOf(EthereumYieldSupplyWithdrawNativeCallData::class.java)
        assertThat((withdraw as EthereumYieldSupplyWithdrawNativeCallData).amount).isEqualTo(amount)
    }

    @Test
    fun `native deposit wrapped in upgradeToAndCall passes validation and unwraps to enterWithNative`() = runTest {
        val blockchain = Blockchain.Ethereum
        val wrapped = YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
            versionStatus = YieldModuleVersionStatus.UpgradeAvailable(
                currentImplementation = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                latestImplementation = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            ),
            originalCallData = YieldSupplyContractCallDataProviderFactory.getEnterWithNativeCallData(),
        )
        val transactionData = TransactionData.Uncompiled(
            amount = Amount(value = BigDecimal("0.5"), blockchain = blockchain),
            fee = Fee.Common(Amount(value = BigDecimal("0.001"), blockchain = blockchain)),
            sourceAddress = "0x1111111111111111111111111111111111111111",
            destinationAddress = "0x2222222222222222222222222222222222222222",
            extras = EthereumTransactionExtras(callData = wrapped),
        )

        assertThat(EthereumTransactionValidator(blockchain).validate(transactionData).isSuccess).isTrue()
        val decoded = EthereumYieldSupplyUpgradeToAndCallCallData.decode(wrapped.dataHex)
        assertThat(decoded).isNotNull()
        assertThat(EthereumYieldSupplyEnterWithNativeCallData.decode(decoded!!.innerCallData.dataHex))
            .isSameInstanceAs(EthereumYieldSupplyEnterWithNativeCallData)
    }

    @Test
    fun `native preparations with a zero max network fee pass validation`() = runTest {
        val blockchain = Blockchain.Ethereum
        val validator = EthereumTransactionValidator(blockchain)
        val preparations = listOf(
            YieldSupplyContractCallDataProviderFactory.getNativeDeployCallData(
                walletAddress = OWNER,
                wrappedNativeAddress = WRAPPED_NATIVE,
                blockchain = blockchain,
            ),
            YieldSupplyContractCallDataProviderFactory.getNativeInitTokenCallData(WRAPPED_NATIVE, blockchain),
            YieldSupplyContractCallDataProviderFactory.wrapWithUpgradeIfNeeded(
                versionStatus = YieldModuleVersionStatus.UpgradeAvailable(
                    currentImplementation = "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                    latestImplementation = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                ),
                originalCallData = YieldSupplyContractCallDataProviderFactory.getNativeReactivateTokenCallData(
                    wrappedNativeAddress = WRAPPED_NATIVE,
                    blockchain = blockchain,
                ),
            ),
        )

        preparations.forEach { callData ->
            val transactionData = TransactionData.Uncompiled(
                amount = Amount(value = BigDecimal.ZERO, blockchain = blockchain),
                fee = Fee.Common(Amount(value = BigDecimal("0.001"), blockchain = blockchain)),
                sourceAddress = OWNER,
                destinationAddress = "0x2222222222222222222222222222222222222222",
                extras = EthereumTransactionExtras(callData = callData),
            )
            assertThat(validator.validate(transactionData).isSuccess).isTrue()
        }
    }

    @Test
    fun `native preparations encode the same call as token preparations with a zero max network fee`() {
        val blockchain = Blockchain.Ethereum
        val zeroFee = Amount(value = BigDecimal.ZERO, blockchain = blockchain)
        val factory = YieldSupplyContractCallDataProviderFactory

        val nativeDeploy = factory.getNativeDeployCallData(OWNER, WRAPPED_NATIVE, blockchain)
        val nativeInit = factory.getNativeInitTokenCallData(WRAPPED_NATIVE, blockchain)
        val nativeReactivate = factory.getNativeReactivateTokenCallData(WRAPPED_NATIVE, blockchain)

        assertThat(nativeDeploy.data).isEqualTo(factory.getDeployCallData(OWNER, WRAPPED_NATIVE, zeroFee).data)
        assertThat(nativeInit.data).isEqualTo(factory.getInitTokenCallData(WRAPPED_NATIVE, zeroFee).data)
        assertThat(nativeReactivate.data).isEqualTo(factory.getReactivateTokenCallData(WRAPPED_NATIVE, zeroFee).data)
    }

    @Test
    fun `token preparations with a zero max network fee fail validation`() {
        val blockchain = Blockchain.Ethereum
        val zeroFee = Amount(value = BigDecimal.ZERO, blockchain = blockchain)
        val factory = YieldSupplyContractCallDataProviderFactory

        val tokenPreparations = listOf(
            factory.getDeployCallData(OWNER, WRAPPED_NATIVE, zeroFee),
            factory.getInitTokenCallData(WRAPPED_NATIVE, zeroFee),
            factory.getReactivateTokenCallData(WRAPPED_NATIVE, zeroFee),
        )

        tokenPreparations.forEach { callData -> assertThat(callData.validate(blockchain)).isFalse() }
    }

    private companion object {
        const val OWNER = "0x1111111111111111111111111111111111111111"
        const val WRAPPED_NATIVE = "0xC02aaA39b223FE8D0A0e5C4F27eAD9083C756Cc2"

        // keccak256("upgradeToAndCall(address,bytes)")[:4]
        const val UPGRADE_TO_AND_CALL_SELECTOR = "4f1ef286"
    }
}