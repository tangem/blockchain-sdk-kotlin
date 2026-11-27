package com.tangem.blockchain.blockchains.aptos

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.aptos.network.AptosNetworkService
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.blockchain.common.transaction.TransactionFee
import com.tangem.blockchain.extensions.Result
import com.tangem.common.extensions.hexToBytes
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.math.BigDecimal

internal class AptosWalletManagerTest {

    private val networkService: AptosNetworkService = mockk {
        coEvery { getGasUnitPrice() } returns Result.Success(GAS_UNIT_PRICE)
    }

    private val wallet = Wallet(
        blockchain = Blockchain.Aptos,
        addresses = setOf(Address(SOURCE)),
        publicKey = Wallet.PublicKey(seedKey = PUBLIC_KEY.hexToBytes(), derivationType = null),
        tokens = emptySet(),
    )

    private val manager = AptosWalletManager(wallet = wallet, networkService = networkService)

    @Test
    fun `GIVEN simulated gas WHEN getFee THEN fee is the gas with the safe factor`() = runBlocking {
        // Arrange
        coEvery { networkService.calculateUsedGasPriceUnit(any()) } returns Result.Success(62L)

        // Act
        val actual = manager.getFee(amount = AMOUNT, destination = DESTINATION)

        // Assert
        assertThat((actual as Result.Success).data).isEqualTo(expectedFee(gasLimit = 93L))
    }

    @Test
    fun `GIVEN balance below fee WHEN simulation fails THEN fee of a plain transfer instead of an error`() =
        runBlocking {
            // Arrange
            wallet.setCoinValue(BigDecimal("0.00009"))
            coEvery { networkService.calculateUsedGasPriceUnit(any()) } returns
                Result.Failure(BlockchainSdkError.FailedToLoadFee)

            // Act
            val actual = manager.getFee(amount = AMOUNT, destination = DESTINATION)

            // Assert
            assertThat((actual as Result.Success).data).isEqualTo(expectedFee(gasLimit = 93L))
        }

    @Test
    fun `GIVEN balance covering fee WHEN simulation fails THEN failed to load fee`() = runBlocking {
        // Arrange
        wallet.setCoinValue(BigDecimal("0.05"))
        coEvery { networkService.calculateUsedGasPriceUnit(any()) } returns
            Result.Failure(BlockchainSdkError.FailedToLoadFee)

        // Act
        val actual = manager.getFee(amount = AMOUNT, destination = DESTINATION)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.FailedToLoadFee)
    }

    @Test
    fun `GIVEN unknown balance WHEN simulation fails THEN failed to load fee`() = runBlocking {
        // Arrange
        coEvery { networkService.calculateUsedGasPriceUnit(any()) } returns
            Result.Failure(BlockchainSdkError.FailedToLoadFee)

        // Act
        val actual = manager.getFee(amount = AMOUNT, destination = DESTINATION)

        // Assert
        assertThat((actual as Result.Failure).error).isEqualTo(BlockchainSdkError.FailedToLoadFee)
    }

    private fun expectedFee(gasLimit: Long) = TransactionFee.Single(
        Fee.Aptos(
            amount = AMOUNT.copy(value = BigDecimal(GAS_UNIT_PRICE * gasLimit.toDouble()).movePointLeft(8)),
            gasUnitPrice = GAS_UNIT_PRICE,
            gasLimit = gasLimit,
        ),
    )

    private companion object {
        const val GAS_UNIT_PRICE = 100L
        const val PUBLIC_KEY = "a0f9d54653cdf48e312dfee5eab3aa882034cf5826efd9a2841ce2d3add5659d"
        const val SOURCE = "0x83759c917b2cb884b7bc959fe98964514d8a57cbf4c933292e28b25ebb46bc35"
        const val DESTINATION = "0x167de12e44cb3aee7c630574d3e814a6aa2995949ffc143903f90350abd69369"

        val AMOUNT = Amount(value = BigDecimal("0.00001"), blockchain = Blockchain.Aptos)
    }
}