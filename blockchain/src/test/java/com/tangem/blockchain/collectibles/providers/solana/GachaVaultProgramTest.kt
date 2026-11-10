package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.common.Blockchain
import org.junit.Test

internal class GachaVaultProgramTest {

    @Test
    fun `GIVEN Solana mainnet WHEN picking the program THEN the mainnet deployment is used`() {
        // Act
        val program = GachaVaultProgram.of(Blockchain.Solana)

        // Assert
        assertThat(program?.programId?.toBase58()).isEqualTo("AQEdKVxXZ8UCVP9WNEoiVgnCMpDy5JcQgbSnvVU5sbLk")
    }

    @Test
    fun `GIVEN Solana devnet WHEN picking the program THEN the devnet deployment is used`() {
        // Act
        val program = GachaVaultProgram.of(Blockchain.SolanaTestnet)

        // Assert
        assertThat(program?.programId?.toBase58()).isEqualTo("FKWs2cd5E9Fi8t2Gqbq6SkgekL4MJwZgkRMrGFcPGVvt")
    }

    @Test
    fun `GIVEN a non Solana blockchain WHEN picking the program THEN there is none`() {
        // Act
        val program = GachaVaultProgram.of(Blockchain.Ethereum)

        // Assert
        assertThat(program).isNull()
    }

    @Test
    fun `GIVEN the mainnet program WHEN deriving the config THEN it matches the account on chain`() {
        // Act
        val config = GachaVaultProgram.MAINNET.configAddress().getOrThrow()

        // Assert
        assertThat(config.toBase58()).isEqualTo("6KYqD3JnqeqGVQfF2f5FrxKKNuKvsb1LS2TFrd25o6C7")
    }

    @Test
    fun `GIVEN the devnet program WHEN deriving the config THEN it matches the account on chain`() {
        // Act
        val config = GachaVaultProgram.DEVNET.configAddress().getOrThrow()

        // Assert
        assertThat(config.toBase58()).isEqualTo("2jrR9vtzhxYiuxB5aTKWQvgH8FVp3xcC9EinhMGwbsZt")
    }
}