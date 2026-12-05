package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.collectibles.providers.solana.model.GachaConfigParser
import org.junit.Test
import java.util.Base64

/**
 * Parses the real `Config` account of the mainnet deployment, `6KYqD3JnqeqGVQfF2f5FrxKKNuKvsb1LS2TFrd25o6C7`.
 */
internal class GachaConfigParserTest {

    private val data = Base64.getDecoder().decode(
        "mwyq4B76zIKtbdnm3fQfKiZwulw19xJe+Y62TcL9MF5YyYuupu7XZMb6evO+2606PWXzaqvJdDGxu+TC0vbg5HymAgNFL11h" +
            "tGWYsTFZUah52DSEhynU5efNEujJABqz15cO6E1rpA/R7AC4Xn5mZ9H4taV2YHJSWtfK9t8pbOWUsJGnMK7nuGQA9AEA/wAA" +
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    )

    @Test
    fun `the mainnet config account is parsed field by field`() {
        val config = requireNotNull(GachaConfigParser.parse(data))

        assertThat(config.admin).isEqualTo("CfzgiAsor8k46oAr1zLybapCbAK44892DYxBJUerNX31")
        assertThat(config.usdcMint).isEqualTo("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v")
        assertThat(config.gachaUsdcAccount).isEqualTo("D9CEogjHA6CpS12F8St9zpSco7pQKJB5uR1RqDsuzQZk")
        assertThat(config.feeUsdcAccount).isEqualTo("F8Svzbz9geNzLYEo6dtyEYhXwTkKT6auJcpC4Nx5aGAB")
        assertThat(config.minFeeBps).isEqualTo(100)
        assertThat(config.maxFeeBps).isEqualTo(500)
        assertThat(config.isPaused).isFalse()
        assertThat(config.bump).isEqualTo(255)
    }

    @Test
    fun `a set paused flag is read`() {
        val paused = data.copyOf().also { it[PAUSED_OFFSET] = 1 }

        assertThat(requireNotNull(GachaConfigParser.parse(paused)).isPaused).isTrue()
    }

    @Test
    fun `fields appended by a compatible upgrade are ignored`() {
        val grown = data + ByteArray(16) { 0x7F }

        assertThat(GachaConfigParser.parse(grown)).isEqualTo(GachaConfigParser.parse(data))
    }

    @Test
    fun `an account of another type is rejected`() {
        // A Vault account read at the config address would otherwise be parsed into plausible-looking addresses.
        val vaultDiscriminator = GachaVaultProgram.discriminator(211, 8, 232, 43, 2, 152, 117, 119)
        val foreign = vaultDiscriminator + data.copyOfRange(vaultDiscriminator.size, data.size)

        assertThat(GachaConfigParser.parse(foreign)).isNull()
    }

    @Test
    fun `truncated data is rejected`() {
        assertThat(GachaConfigParser.parse(data.copyOf(data.size - 1))).isNull()
        assertThat(GachaConfigParser.parse(ByteArray(0))).isNull()
    }

    private companion object {
        const val PAUSED_OFFSET = 140
    }
}