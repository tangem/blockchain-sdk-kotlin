package com.tangem.blockchain.yieldsupply

import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.yieldsupply.addressfactory.YieldSupplyContractAddresses
import com.tangem.blockchain.yieldsupply.providers.YieldModuleVersionStatus
import com.tangem.blockchain.yieldsupply.providers.YieldSupplyStatus
import java.math.BigDecimal

internal object DefaultYieldSupplyProvider : YieldSupplyProvider {

    override fun isSupported(): Boolean = false

    override fun getYieldSupplyContractAddresses(): YieldSupplyContractAddresses? = null

    override suspend fun getYieldModuleAddress(): String = EthereumUtils.ZERO_ADDRESS

    override suspend fun calculateYieldModuleAddress(): String = EthereumUtils.ZERO_ADDRESS

    override suspend fun getServiceFee(): BigDecimal = BigDecimal.ZERO

    override suspend fun getYieldSupplyStatus(tokenContractAddress: String): YieldSupplyStatus? = null

    override suspend fun getBalance(yieldSupplyStatus: YieldSupplyStatus, token: Token): Amount =
        Amount(Blockchain.Unknown)

    override suspend fun getEffectiveProtocolBalance(token: Token): BigDecimal = BigDecimal.ZERO

    override suspend fun isAllowedToSpend(token: Token): Boolean = false

    override suspend fun checkModuleVersionStatus(): YieldModuleVersionStatus = YieldModuleVersionStatus.NotDeployed

    override fun isAtLeastV2(versionStatus: YieldModuleVersionStatus): Boolean = false

    // Lending reads have no safe default: a zero address, "not suspended" or zero liquidity would be
    // taken for a real answer, so they fail like the Ethereum provider does when it cannot read them.

    override suspend fun getWrappedNative(): String = unsupported()

    override suspend fun getAavePoolAddress(): String = unsupported()

    override suspend fun isEntrySuspended(tokenContractAddress: String): Boolean = unsupported()

    override suspend fun getVirtualUnderlyingBalance(tokenContractAddress: String, decimals: Int): BigDecimal =
        unsupported()

    override suspend fun isSwapSpenderAllowed(spenderAddress: String): Boolean = false

    override suspend fun isSwapTargetAllowed(targetAddress: String): Boolean = false

    private fun unsupported(): Nothing =
        throw BlockchainSdkError.UnsupportedOperation("Yield supply is not supported for this blockchain")
}