package com.tangem.blockchain.collectibles.providers.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.collectibles.providers.solana.model.GachaConfigParser
import org.junit.Test
import java.util.Base64

/**
 * Parses the real `Config` account of the devnet deployment, `2jrR9vtzhxYiuxB5aTKWQvgH8FVp3xcC9EinhMGwbsZt`.
 */
internal class GachaConfigParserTest {

    private val data = Base64.getDecoder().decode(
        "mwyq4B76zIKtbdnm3fQfKiZwulw19xJe+Y62TcL9MF5YyYuupu7XZOkoOVUJZf/U1krKr0bUXfcxjltPV8kMSH1gYl2Cm4N7" +
            "fy0cuyqWE898cxB+2eWbsly3UMvNn28ivBeM36RXWJqDYns9odIGonY0uuju24A9Rmp0PzTCH4ogzNL9Zgl/mGQA9AEA/wAA" +
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    )

    @Test
    fun `the devnet config account is parsed field by field`() {
        val config = requireNotNull(GachaConfigParser.parse(data))

        assertThat(config.admin).isEqualTo("CfzgiAsor8k46oAr1zLybapCbAK44892DYxBJUerNX31")
        // Collector Crypt's own mint, deliberately not Circle's USDC.
        assertThat(config.usdcMint).isEqualTo("Gh9ZwEmdLJ8DscKNTkTqPbNwLNNBjuSzaG9Vp2KGtKJr")
        assertThat(config.gachaUsdcAccount).isEqualTo("9ZSgA3PMjeAU8K6CWzgJ8oDnhZwwSgHZu6KP3X95t7Jq")
        assertThat(config.feeUsdcAccount).isEqualTo("9qsWLjBgicHNncaM1qtLb4jqj4a4NixMwvNXNmsqQyV9")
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