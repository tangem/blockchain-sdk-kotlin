package com.tangem.blockchain.blockchains.ethereum

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.network.ContractCallData
import com.tangem.blockchain.blockchains.ethereum.network.EthereumNetworkProvider
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionBuilder
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.smartcontract.CompiledSmartContractCallData
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.nft.DefaultNFTProvider
import com.tangem.blockchain.tokenbalance.DefaultTokenBalanceProvider
import com.tangem.blockchain.transactionhistory.DefaultTransactionHistoryProvider
import com.tangem.blockchain.yieldsupply.DefaultYieldSupplyProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

internal class EthereumWalletManagerCallContractTest {

    private val networkProvider: EthereumNetworkProvider = mockk()

    private val wallet = Wallet(
        blockchain = Blockchain.Ethereum,
        addresses = setOf(Address(WALLET_ADDRESS)),
        publicKey = Wallet.PublicKey(seedKey = ByteArray(size = 65) { 1 }, derivationType = null),
        tokens = emptySet(),
    )

    private val manager = EthereumWalletManager(
        wallet = wallet,
        transactionBuilder = EthereumTransactionBuilder.create(wallet = wallet),
        networkProvider = networkProvider,
        transactionHistoryProvider = DefaultTransactionHistoryProvider,
        nftProvider = DefaultNFTProvider,
        tokenBalanceProvider = DefaultTokenBalanceProvider,
        supportsENS = false,
        yieldSupplyProvider = DefaultYieldSupplyProvider,
    )

    private val callData = CompiledSmartContractCallData(byteArrayOf(0x12, 0x34, 0xab.toByte()))
    private val expectedRequest = ContractCallData(to = CONTRACT_ADDRESS, data = "0x1234ab")

    @Test
    fun `GIVEN provider answers WHEN callContract THEN raw hex is returned and request matches`() = runBlocking {
        // Arrange
        coEvery { networkProvider.callContract(expectedRequest) } returns Result.Success(RESPONSE)

        // Act
        val actual = manager.callContract(CONTRACT_ADDRESS, callData)

        // Assert
        assertThat(actual).isEqualTo(Result.Success(RESPONSE))
        coVerify(exactly = 1) { networkProvider.callContract(expectedRequest) }
    }

    @Test
    fun `GIVEN provider fails WHEN callContract THEN failure is propagated`() = runBlocking {
        // Arrange
        val failure = Result.Failure(BlockchainSdkError.CustomError("rpc down"))
        coEvery { networkProvider.callContract(expectedRequest) } returns failure

        // Act
        val actual = manager.callContract(CONTRACT_ADDRESS, callData)

        // Assert
        assertThat(actual).isEqualTo(failure)
    }

    private companion object {
        const val WALLET_ADDRESS = "0x1111111111111111111111111111111111111111"
        const val CONTRACT_ADDRESS = "0x2222222222222222222222222222222222222222"
        const val RESPONSE = "0x00000000000000000000000000000000000000000000000000000000000000ab"
    }
}