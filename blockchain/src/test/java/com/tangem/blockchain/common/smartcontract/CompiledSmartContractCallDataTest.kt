package com.tangem.blockchain.common.smartcontract

import com.google.common.truth.Truth.assertThat
import org.junit.Test

internal class CompiledSmartContractCallDataTest {

    @Test
    fun `GIVEN same bytes WHEN compared THEN equal by content`() {
        // Arrange
        val first = CompiledSmartContractCallData(byteArrayOf(0x09, 0x5e, 0xa7.toByte(), 0xb3.toByte(), 0xaa.toByte()))
        val second = CompiledSmartContractCallData(byteArrayOf(0x09, 0x5e, 0xa7.toByte(), 0xb3.toByte(), 0xaa.toByte()))
        val other = CompiledSmartContractCallData(byteArrayOf(0x09, 0x5e, 0xa7.toByte(), 0xb3.toByte(), 0xbb.toByte()))

        // Assert
        assertThat(first).isEqualTo(second)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
        assertThat(first).isNotEqualTo(other)
    }
}