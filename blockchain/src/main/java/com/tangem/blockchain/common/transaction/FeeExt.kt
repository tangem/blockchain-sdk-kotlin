package com.tangem.blockchain.common.transaction

import java.math.BigDecimal
import java.math.BigInteger

/**
 * Same price per gas for [gasLimit]; null for a fee not paid per gas in the coin.
 *
 * Reprices execution gas only: the L1 data and operator fees of OP Stack chains depend on each transaction's
 * calldata, so they are not carried over and must be estimated per transaction.
 */
fun Fee.Ethereum.withGasLimit(gasLimit: BigInteger): Fee.Ethereum? = when (this) {
    is Fee.Ethereum.Legacy -> effectiveGasPrice()?.let { price ->
        copy(gasLimit = gasLimit, amount = amountFor(price, gasLimit))
    }
    is Fee.Ethereum.EIP1559 -> copy(gasLimit = gasLimit, amount = amountFor(maxFeePerGas, gasLimit))
    is Fee.Ethereum.TokenCurrency -> null
}

/** A zero gas price means "derive it from the amount", as the transaction builder does when signing */
private fun Fee.Ethereum.Legacy.effectiveGasPrice(): BigInteger? {
    if (gasPrice.signum() != 0) return gasPrice
    if (gasLimit.signum() <= 0) return null
    val feeWei = amount.value?.movePointRight(amount.decimals)?.toBigInteger() ?: return null
    return feeWei.divide(gasLimit)
}

private fun Fee.Ethereum.amountFor(pricePerGas: BigInteger, gasLimit: BigInteger) = amount.copy(
    value = BigDecimal(pricePerGas * gasLimit).movePointLeft(amount.decimals),
)