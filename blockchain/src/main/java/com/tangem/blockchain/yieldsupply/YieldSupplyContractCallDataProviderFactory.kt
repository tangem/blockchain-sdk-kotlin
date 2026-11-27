package com.tangem.blockchain.yieldsupply

import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.factory.EthereumYieldSupplyDeployCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.*
import com.tangem.blockchain.yieldsupply.providers.YieldModuleUpgradeUnavailableException
import com.tangem.blockchain.yieldsupply.providers.YieldModuleVersionIndeterminateException
import com.tangem.blockchain.yieldsupply.providers.YieldModuleVersionStatus
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Factory to provide [SmartContractCallData] for Yield Module operations.
 */
object YieldSupplyContractCallDataProviderFactory {

    /**
     * Provides call data for deploying a yield supply contract.
     *
     * @param walletAddress The address of the wallet.
     * @param tokenContractAddress The address of the token contract.
     * @param maxNetworkFee The maximum network fee for the transaction.
     * @return [SmartContractCallData] for deploying the yield supply contract.
     */
    fun getDeployCallData(
        walletAddress: String,
        tokenContractAddress: String,
        maxNetworkFee: Amount,
    ): SmartContractCallData = EthereumYieldSupplyDeployCallData(
        address = walletAddress,
        tokenContractAddress = tokenContractAddress,
        maxNetworkFee = maxNetworkFee,
    )

    /**
     * Provides call data for initializing a yield token.
     *
     * @param tokenContractAddress The address of the token contract.
     * @param maxNetworkFee The maximum network fee for the transaction.
     * @return [SmartContractCallData] for initializing the yield token.
     */
    fun getInitTokenCallData(tokenContractAddress: String, maxNetworkFee: Amount): SmartContractCallData =
        EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )

    /**
     *  Provides call data for reactivating a yield token.
     *
     *  @param tokenContractAddress The address of the token contract.
     *  @param maxNetworkFee The maximum network fee for the transaction.
     *  @return [SmartContractCallData] for reactivating the yield token.
     */
    fun getReactivateTokenCallData(tokenContractAddress: String, maxNetworkFee: Amount): SmartContractCallData =
        EthereumYieldSupplyReactivateTokenCallData(
            tokenContractAddress = tokenContractAddress,
            maxNetworkFee = maxNetworkFee,
        )

    /**
     * Provides call data for entering a yield supply position.
     *
     * @param tokenContractAddress The address of the token contract.
     * @return [SmartContractCallData] for entering the yield supply position.
     */
    fun getEnterCallData(tokenContractAddress: String): SmartContractCallData = EthereumYieldSupplyEnterCallData(
        tokenContractAddress = tokenContractAddress,
    )

    /**
     * Provides call data for entering a yield supply position with an explicit [amount].
     *
     * @param tokenContractAddress The address of the token contract.
     * @param amount The amount to enter the protocol with.
     * @return [SmartContractCallData] for `enterProtocolByOwner(address,uint256)`.
     */
    fun getEnterCallData(tokenContractAddress: String, amount: BigInteger): SmartContractCallData =
        EthereumYieldSupplyEnterCallData(
            tokenContractAddress = tokenContractAddress,
            amount = amount,
        )

    /**
     * Provides call data for exiting a yield supply position.
     *
     * @param tokenContractAddress The address of the token contract.
     * @return [SmartContractCallData] for exiting the yield supply position.
     */
    fun getExitCallData(tokenContractAddress: String): SmartContractCallData = EthereumYieldSupplyExitCallData(
        tokenContractAddress = tokenContractAddress,
    )

    /**
     * Provides call data for partially withdrawing [amount] of a yield token from the user's yield module.
     *
     * @param tokenContractAddress The address of the token contract.
     * @param amount The amount to withdraw.
     * @return [SmartContractCallData] for `withdraw(address,uint256)`.
     */
    fun getWithdrawCallData(tokenContractAddress: String, amount: Amount): SmartContractCallData =
        EthereumYieldSupplyWithdrawCallData(
            tokenContractAddress = tokenContractAddress,
            amount = amount,
        )

    /**
     * Provides call data for deploying a yield module that holds the wrapped native coin. The keeper never tops a
     * wrapped native coin up, so its max network fee is zero, which the token deploy call data rejects.
     *
     * @param walletAddress The address of the wallet.
     * @param wrappedNativeAddress The address of the wrapped native coin contract.
     * @param blockchain The blockchain of the wrapped native coin.
     * @return [SmartContractCallData] for `deployYieldModule(address,address,uint240)`.
     */
    fun getNativeDeployCallData(
        walletAddress: String,
        wrappedNativeAddress: String,
        blockchain: Blockchain,
    ): SmartContractCallData = EthereumYieldSupplyDeployCallData(
        address = walletAddress,
        tokenContractAddress = wrappedNativeAddress,
        maxNetworkFee = zeroFee(blockchain),
        isFeeRequired = false,
    )

    /**
     * Provides call data for initializing the wrapped native coin in an existing yield module, with a zero max
     * network fee as in [getNativeDeployCallData].
     *
     * @param wrappedNativeAddress The address of the wrapped native coin contract.
     * @param blockchain The blockchain of the wrapped native coin.
     * @return [SmartContractCallData] for `initYieldToken(address,uint240)`.
     */
    fun getNativeInitTokenCallData(wrappedNativeAddress: String, blockchain: Blockchain): SmartContractCallData =
        EthereumYieldSupplyInitTokenCallData(
            tokenContractAddress = wrappedNativeAddress,
            maxNetworkFee = zeroFee(blockchain),
            isFeeRequired = false,
        )

    /**
     * Provides call data for reactivating the wrapped native coin in a yield module, with a zero max network fee as
     * in [getNativeDeployCallData].
     *
     * @param wrappedNativeAddress The address of the wrapped native coin contract.
     * @param blockchain The blockchain of the wrapped native coin.
     * @return [SmartContractCallData] for `reactivateToken(address,uint240)`.
     */
    fun getNativeReactivateTokenCallData(wrappedNativeAddress: String, blockchain: Blockchain): SmartContractCallData =
        EthereumYieldSupplyReactivateTokenCallData(
            tokenContractAddress = wrappedNativeAddress,
            maxNetworkFee = zeroFee(blockchain),
            isFeeRequired = false,
        )

    /**
     * Provides call data for supplying the native coin sent with the transaction to the protocol.
     *
     * @return [SmartContractCallData] for `enterProtocolByOwnerWithNative()`.
     */
    fun getEnterWithNativeCallData(): SmartContractCallData = EthereumYieldSupplyEnterWithNativeCallData

    /**
     * Provides call data for partially withdrawing [amount] of the wrapped native position as the native coin.
     *
     * @param amount The amount to withdraw, in the native coin.
     * @return [SmartContractCallData] for `withdrawNative(uint256)`.
     */
    fun getWithdrawNativeCallData(amount: Amount): SmartContractCallData =
        EthereumYieldSupplyWithdrawNativeCallData(amount = amount)

    /**
     * Provides call data for withdrawing the whole wrapped native position as the native coin and deactivating it.
     *
     * @return [SmartContractCallData] for `withdrawAndDeactivateNative()`.
     */
    fun getExitNativeCallData(): SmartContractCallData = EthereumYieldSupplyExitNativeCallData

    /**
     * Wraps the given call data with an upgrade-and-call transaction if the module version is outdated.
     *
     * @param versionStatus The current version status of the yield module.
     * @param originalCallData The original call data to wrap.
     * @return The original call data if the module is up-to-date,
     *         or wrapped call data with [EthereumYieldSupplyUpgradeToAndCallCallData] if an upgrade is available.
     * @throws YieldModuleUpgradeUnavailableException if the module is outdated but cannot be upgraded.
     * @throws YieldModuleVersionIndeterminateException if the module version cannot be determined
     *         (e.g. RPC failure) — proceeding could route the call through an outdated proxy.
     */
    fun wrapWithUpgradeIfNeeded(
        versionStatus: YieldModuleVersionStatus,
        originalCallData: SmartContractCallData,
    ): SmartContractCallData = when (versionStatus) {
        is YieldModuleVersionStatus.UpToDate,
        is YieldModuleVersionStatus.NotDeployed,
        -> originalCallData
        is YieldModuleVersionStatus.UpgradeAvailable -> EthereumYieldSupplyUpgradeToAndCallCallData(
            newImplementation = versionStatus.latestImplementation,
            innerCallData = originalCallData,
        )
        is YieldModuleVersionStatus.UpgradeUnavailable -> throw YieldModuleUpgradeUnavailableException(
            currentImplementation = versionStatus.currentImplementation,
        )
        is YieldModuleVersionStatus.Indeterminate -> throw YieldModuleVersionIndeterminateException(
            reason = versionStatus.reason,
        )
    }

    /**
     * Like [wrapWithUpgradeIfNeeded] but never throws: wraps only when an upgrade is available,
     * otherwise returns [originalCallData] as is.
     */
    fun wrapWithUpgradeIfAvailable(
        versionStatus: YieldModuleVersionStatus,
        originalCallData: SmartContractCallData,
    ): SmartContractCallData = when (versionStatus) {
        is YieldModuleVersionStatus.UpgradeAvailable -> EthereumYieldSupplyUpgradeToAndCallCallData(
            newImplementation = versionStatus.latestImplementation,
            innerCallData = originalCallData,
        )
        is YieldModuleVersionStatus.UpToDate,
        is YieldModuleVersionStatus.NotDeployed,
        is YieldModuleVersionStatus.UpgradeUnavailable,
        is YieldModuleVersionStatus.Indeterminate,
        -> originalCallData
    }

    /**
     * Provides call data for sending amount from yield module
     *
     * @param tokenContractAddress The address of the token contract.
     * @param destinationAddress Destination address.
     * @param amount Sending amount.
     *
     * @return [SmartContractCallData] for sending while in yield supply.
     */
    fun getSendCallData(
        tokenContractAddress: String,
        destinationAddress: String,
        amount: Amount,
    ): SmartContractCallData = EthereumYieldSupplySendCallData(
        tokenContractAddress = tokenContractAddress,
        destinationAddress = destinationAddress,
        amount = amount,
    )

    private fun zeroFee(blockchain: Blockchain): Amount = Amount(blockchain).copy(value = BigDecimal.ZERO)
}