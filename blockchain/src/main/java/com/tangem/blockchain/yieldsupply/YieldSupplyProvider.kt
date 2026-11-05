package com.tangem.blockchain.yieldsupply

import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.yieldsupply.addressfactory.YieldSupplyContractAddresses
import com.tangem.blockchain.yieldsupply.providers.YieldModuleVersionStatus
import com.tangem.blockchain.yieldsupply.providers.YieldSupplyStatus
import java.math.BigDecimal

/**
 *  Interface defining a provider for yield module services.
 */
interface YieldSupplyProvider {

    /** Checks if the yield module is supported on the current blockchain network */
    fun isSupported(): Boolean

    /**
     *  Retrieves the addresses of the factory and processor contracts for the yield module.
     *  @return A [YieldSupplyContractAddresses] object containing the contract addresses.
     **/
    fun getYieldSupplyContractAddresses(): YieldSupplyContractAddresses?

    /**
     *  Retrieves the service fee associated with yield module.
     *
     *  @return The service fee as a [BigDecimal].
     */
    suspend fun getServiceFee(): BigDecimal

    /**
     *  Retrieves the address of the deployed yield contract.
     *
     *  @return The yield contract address as a [String].
     */
    suspend fun getYieldModuleAddress(): String

    /**
     *  Calculates and retrieves the yield contract address for the wallet address
     *
     *  @return The calculated yield contract address as a [String].
     */
    suspend fun calculateYieldModuleAddress(): String

    /**
     *  Retrieves the status of a specific yield token.
     *
     *  @param tokenContractAddress The contract address of the yield token.
     *  @return The [YieldSupplyStatus] containing status information, or null if not found.
     */
    suspend fun getYieldSupplyStatus(tokenContractAddress: String): YieldSupplyStatus?

    /**
     *  Retrieves the balance of a specific yield token for the wallet.
     *
     *  @param yieldSupplyStatus The status of the yield supply.
     *  @param token The yield token for which to retrieve the balance.
     *  @return The balance as an [Amount].
     */
    suspend fun getBalance(yieldSupplyStatus: YieldSupplyStatus, token: Token): Amount

    /**
     *  Retrieves the balance (excluding service fee) of the underlying protocol assets for a specific yield token
     *
     *  @param token The yield token for which to retrieve the protocol balance.
     *  @return The protocol balance as a [BigDecimal].
     */
    suspend fun getEffectiveProtocolBalance(token: Token): BigDecimal

    /**
     *  Checks if the wallet is allowed to spend the specified yield token.
     *
     *  @param token The yield token for which to check allowance.
     *  @return True if allowed to spend, false otherwise.
     */
    suspend fun isAllowedToSpend(token: Token): Boolean

    /**
     *  Checks the version status of the user's Yield Module contract.
     *  Determines if the module is up-to-date, needs an upgrade, or cannot be upgraded.
     *
     *  @return The [YieldModuleVersionStatus] representing the current module state.
     */
    suspend fun checkModuleVersionStatus(): YieldModuleVersionStatus

    /**
     *  Checks if the user's deployed Yield Module, in the given [versionStatus], already has the calls V2 introduced:
     *  `enterProtocolByOwner(token, amount)` and `withdraw(token, amount)`. An outdated module the factory can't
     *  upgrade still has them when it is on V2 or later, so they can be sent to it without an upgrade.
     *
     *  @param versionStatus The status [checkModuleVersionStatus] returned.
     *  @return False when the module is not deployed, its version is unknown, or it needs an upgrade first.
     */
    fun isAtLeastV2(versionStatus: YieldModuleVersionStatus): Boolean

    /**
     *  Retrieves the wrapped native token (e.g. WETH) the yield module uses.
     *
     *  Read from the latest module implementation, so it is available before the module is deployed or
     *  upgraded. Throws when it cannot be read.
     */
    suspend fun getWrappedNative(): String

    /**
     *  Retrieves the address of the Aave pool the yield module supplies to.
     *
     *  Read from the latest module implementation, like [getWrappedNative]. Throws when it cannot be read.
     */
    suspend fun getAavePoolAddress(): String

    /**
     *  Checks whether new deposits of the given yield token into the user's yield module are suspended.
     *
     *  Returns false when the factory confirms that the module is not deployed, or when the module implementation
     *  predates entry suspension (before V3). Throws when the answer cannot be read, including a failed module
     *  address lookup.
     *
     *  @param tokenContractAddress The contract address of the yield token.
     */
    suspend fun isEntrySuspended(tokenContractAddress: String): Boolean

    /**
     *  Retrieves the liquidity of the given asset available in the Aave pool, i.e. how much of it
     *  can be withdrawn right now. The pool is the one returned by [getAavePoolAddress].
     *  Throws when it cannot be read.
     *
     *  @param tokenContractAddress The contract address of the asset.
     */
    suspend fun getVirtualUnderlyingBalance(tokenContractAddress: String, decimals: Int): BigDecimal

    /**
     *  Checks if the given spender address is allowed in the SwapExecutionRegistry.
     *
     *  @param spenderAddress The address to check.
     *  @return True if the spender is allowed, false otherwise.
     */
    suspend fun isSwapSpenderAllowed(spenderAddress: String): Boolean

    /**
     *  Checks if the given target address is allowed in the SwapExecutionRegistry.
     *
     *  @param targetAddress The address to check.
     *  @return True if the target is allowed, false otherwise.
     */
    suspend fun isSwapTargetAllowed(targetAddress: String): Boolean
}