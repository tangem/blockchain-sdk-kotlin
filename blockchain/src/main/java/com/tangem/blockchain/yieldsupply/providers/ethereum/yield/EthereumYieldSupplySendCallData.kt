package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiAddress
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiArgumentsOrNull
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiRawAmount
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.bigIntegerValue
import com.tangem.blockchain.extensions.hexToFixedSizeBytes
import com.tangem.blockchain.extensions.toFixedSizeBytes
import com.tangem.common.extensions.hexToBytes

/**
 *  Call data for the method that reactivates a previously deactivated yield token,
 *  allowing users to resume their participation in the associated yield protocol.
 *
 *  Signature: `send(address,address,uint)`
 */
class EthereumYieldSupplySendCallData(
    val tokenContractAddress: String,
    val destinationAddress: String,
    val amount: Amount,
) : SmartContractCallData {
    override val methodId: String = METHOD_ID
    override val data: ByteArray
        get() {
            val prefixData = methodId.hexToBytes()
            val tokenContractAddressData = tokenContractAddress.hexToFixedSizeBytes()
            val destinationAddressData = destinationAddress.hexToFixedSizeBytes()
            val amountData = amount.bigIntegerValue()?.toFixedSizeBytes() ?: error("Invalid token transfer amount")

            return prefixData + tokenContractAddressData + destinationAddressData + amountData
        }

    override fun validate(blockchain: Blockchain): Boolean {
        return blockchain.validateAddress(tokenContractAddress) && tokenContractAddress.isNotZeroAddress() &&
            blockchain.validateAddress(destinationAddress) && destinationAddress.isNotZeroAddress()
    }

    companion object {
        const val METHOD_ID = "0x0779afe6"

        private const val WORD_LENGTH = EthereumUtils.WORD_BYTES
        private const val ARGUMENTS_LENGTH = WORD_LENGTH * 3

        /** Decodes a flat `send` call; the amount comes back in the smallest units */
        fun decode(rawData: String): EthereumYieldSupplySendCallData? {
            val arguments = rawData.abiArgumentsOrNull(METHOD_ID)?.takeIf { it.size == ARGUMENTS_LENGTH } ?: return null
            val tokenContractAddress = arguments.abiAddress(at = 0)?.takeIf { it.isNotZeroAddress() } ?: return null
            val destinationAddress = arguments.abiAddress(at = WORD_LENGTH)?.takeIf { it.isNotZeroAddress() }
                ?: return null
            val amount = arguments.abiRawAmount(at = WORD_LENGTH * 2) ?: return null

            return EthereumYieldSupplySendCallData(
                tokenContractAddress = tokenContractAddress,
                destinationAddress = destinationAddress,
                amount = amount,
            )
        }
    }
}