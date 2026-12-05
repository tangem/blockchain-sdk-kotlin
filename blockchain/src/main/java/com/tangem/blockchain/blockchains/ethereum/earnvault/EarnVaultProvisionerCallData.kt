package com.tangem.blockchain.blockchains.ethereum.earnvault

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.yieldsupply.providers.decodeAbiAddress
import com.tangem.common.extensions.hexToBytes

/** Signature: `provisioner()` on an Earn vault contract */
object EarnVaultProvisionerCallData : SmartContractCallData {

    override val methodId: String = "0x7e94eab9"

    override val data: ByteArray = methodId.hexToBytes()

    override fun validate(blockchain: Blockchain): Boolean = blockchain.isEvm()

    /** Returns null when [response] isn't one ABI-encoded non-zero address. */
    fun decodeAddress(response: String): String? = runCatching { response.decodeAbiAddress() }.getOrNull()
}