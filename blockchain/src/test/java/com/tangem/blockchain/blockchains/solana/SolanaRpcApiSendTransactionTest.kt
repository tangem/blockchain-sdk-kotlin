package com.tangem.blockchain.blockchains.solana

import android.util.Base64
import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcApi
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.p2p.solanaj.rpc.RpcClient

internal class SolanaRpcApiSendTransactionTest {

    private val params = slot<List<Any>>()
    private val rpcClient: RpcClient = mockk {
        every { call("sendTransaction", capture(params), String::class.java) } returns "hash"
    }

    @Before
    fun setUp() {
        mockkStatic(Base64::class)
        every { Base64.encodeToString(any(), any()) } returns "dHg="
    }

    @After
    fun tearDown() {
        unmockkStatic(Base64::class)
    }

    @Test
    fun `GIVEN signed transaction WHEN sendSignedTransaction THEN preflight runs at confirmed commitment`() {
        // Act
        SolanaRpcApi(rpcClient).sendSignedTransaction(byteArrayOf(1))

        // Assert
        assertThat(params.captured).isEqualTo(
            listOf(
                "dHg=",
                mapOf(
                    "encoding" to "base64",
                    "maxRetries" to 12,
                    "skipPreflight" to false,
                    "preflightCommitment" to "confirmed",
                ),
            ),
        )
    }
}