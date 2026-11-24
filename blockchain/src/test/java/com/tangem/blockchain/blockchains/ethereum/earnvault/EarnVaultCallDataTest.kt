package com.tangem.blockchain.blockchains.ethereum.earnvault

import com.google.common.truth.Truth.assertThat
import org.junit.Test

internal class EarnVaultCallDataTest {

    @Test
    fun `GIVEN provisioner WHEN call data built THEN only selector`() {
        // Act
        val callData = EarnVaultProvisionerCallData

        // Assert
        assertThat(callData.methodId).isEqualTo("0x7e94eab9")
        assertThat(callData.dataHex.lowercase()).isEqualTo("0x7e94eab9")
    }

    @Test
    fun `GIVEN padded address word WHEN decodeAddress THEN last 20 bytes`() {
        // Arrange
        val response = "0x" + "0".repeat(24) + "ab".repeat(20)

        // Act
        val actual = EarnVaultProvisionerCallData.decodeAddress(response)

        // Assert
        assertThat(actual).isEqualTo("0x" + "ab".repeat(20))
    }

    @Test
    fun `GIVEN uppercase word WHEN decodeAddress THEN address case kept`() {
        // Arrange
        val response = "0x" + "0".repeat(24) + "AB".repeat(20)

        // Act
        val actual = EarnVaultProvisionerCallData.decodeAddress(response)

        // Assert
        assertThat(actual).isEqualTo("0x" + "AB".repeat(20))
    }

    @Test
    fun `GIVEN invalid or short responses WHEN decodeAddress THEN null for each`() {
        // Arrange
        val responses = listOf("0x", "0x1234", "", "0xzz", "0x" + "0g".repeat(32))

        // Act
        val decodedNotNull = responses.filter { EarnVaultProvisionerCallData.decodeAddress(it) != null }

        // Assert
        assertThat(decodedNotNull).isEmpty()
    }

    @Test
    fun `GIVEN zero address word WHEN decodeAddress THEN null`() {
        // Arrange
        val response = "0x" + "0".repeat(64)

        // Act
        val actual = EarnVaultProvisionerCallData.decodeAddress(response)

        // Assert
        assertThat(actual).isNull()
    }

    @Test
    fun `GIVEN non zero upper bytes WHEN decodeAddress THEN null`() {
        // Arrange
        val response = "0x" + "0".repeat(23) + "1" + "ab".repeat(20)

        // Act
        val actual = EarnVaultProvisionerCallData.decodeAddress(response)

        // Assert
        assertThat(actual).isNull()
    }
}