package com.tangem.blockchain.common.smartcontract

import com.tangem.blockchain.common.Blockchain
import org.komputing.khex.extensions.toHexString

/**
 * Model for already compiled smart contract call data.
 * If some service or provider sent ready to send transaction data
 */
data class CompiledSmartContractCallData(
    override val data: ByteArray,
) : SmartContractCallData {
    override val methodId: String = data.take(n = 4).toHexString()
    override fun validate(blockchain: Blockchain): Boolean = true

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompiledSmartContractCallData) return false

        return data.contentEquals(other.data)
    }

    override fun hashCode(): Int = data.contentHashCode()
}