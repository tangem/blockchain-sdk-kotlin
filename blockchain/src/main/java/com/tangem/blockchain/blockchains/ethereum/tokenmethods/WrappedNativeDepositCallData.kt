package com.tangem.blockchain.blockchains.ethereum.tokenmethods

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.common.extensions.hexToBytes

/** Signature: `deposit()` on a wrapped native token (WETH9) */
object WrappedNativeDepositCallData : SmartContractCallData {

    override val methodId: String = "0xd0e30db0"

    override val data: ByteArray = methodId.hexToBytes()

    override fun validate(blockchain: Blockchain): Boolean = blockchain.isEvm()
}