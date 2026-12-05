package com.tangem.blockchain.common

/**
 * Blockchain feature toggles
 *
 * @property isYieldBalanceSeparated when true, token balances are the plain ERC-20 `balanceOf` of the wallet even if
 * yield is active, so funds supplied through the Yield Module are no longer folded into the token amount. The supplied
 * position must then be read separately via [com.tangem.blockchain.yieldsupply.YieldSupplyProvider].
 * @property isSolanaPnftUniversalApiEnabled when true (with [isSolanaCoreNftEnabled]), Solana pNFTs are also requested
 * from the Moralis Universal API and fill the attributes the legacy gateway misses (Collector Crypt cards).
 *
[REDACTED_AUTHOR]
 */
class BlockchainFeatureToggles(
    val isYieldSupplyEnabled: Boolean,
    val isYieldModeSwapEnabled: Boolean = false,
    val isPendingTransactionsEnabled: Boolean = false,
    val isSolanaTxHistoryEnabled: Boolean = false,
    val isXrpTxHistoryEnabled: Boolean = false,
    val isSolanaScaledUiAmountEnabled: Boolean = false,
    val isHederaErc20Enabled: Boolean = false,
    val isStateOverrideGasEstimateEnabled: Boolean = false,
    val isMonadEnabled: Boolean = false,
    val isYieldModuleV3Enabled: Boolean = false,
    val isSolanaCoreNftEnabled: Boolean = false,
    val isYieldBalanceSeparated: Boolean = false,
    val isSolanaPnftUniversalApiEnabled: Boolean = false,
)