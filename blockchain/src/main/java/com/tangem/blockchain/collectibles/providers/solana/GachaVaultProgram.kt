package com.tangem.blockchain.collectibles.providers.solana

import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule.Effect
import com.tangem.blockchain.blockchains.solana.solanaj.core.createAssociatedSolanaTokenAddress
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.common.Blockchain
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.programs.Program

/**
 * Addresses and derivations of the `tangem_gacha_vault` Anchor program, deployed under a different id on each network.
 *
 * Seeds, account layouts and discriminators follow the program IDL, which is regenerated on every redeploy and is
 * not published on chain. After a redeploy the derivations here have to be re-checked against the current IDL.
 */
internal class GachaVaultProgram private constructor(val programId: PublicKey) {

    /**
     * What a gasless sponsor pays for in this program's transactions, on top of the fee: the rent of the vault

     * the Associated Token rule because its owner is the vault the sponsor has just paid for. `buyback_pnft` never
     * goes through gasless.
     */
    val gaslessInstructionRules: List<SolanaGaslessInstructionRule> by lazy {
        val programId = programId.toByteArray()
        SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT + listOf(
            SolanaGaslessInstructionRule.anchor(
                programId = programId,
                instructionName = "init_vault",
                effect = Effect.SponsoredRent(
                    payerSlot = 2,
                    createdAccountSlot = 0,
                    ownerSlot = 1,
                    canOwnSponsoredAccounts = true,
                ),
            ),
            SolanaGaslessInstructionRule.anchor(
                programId = programId,
                instructionName = "buyback_pnft",
                effect = Effect.ExcludedFromGasless,
            ),
        )
    }

    /**
     * `PDA(["config"], programId)`. Resolves to `6KYqD3JnqeqGVQfF2f5FrxKKNuKvsb1LS2TFrd25o6C7` on mainnet and to
     * `2jrR9vtzhxYiuxB5aTKWQvgH8FVp3xcC9EinhMGwbsZt` on devnet.
     */
    fun configAddress(): Result<PublicKey> = runCatching {
        PublicKey.findProgramAddress(listOf(configSeed), programId).address
    }

    /** `PDA(["vault", owner], programId)`. The vault address depends on the owner key only. */
    fun vaultAddress(owner: PublicKey): Result<PublicKey> = runCatching {
        PublicKey.findProgramAddress(listOf(vaultSeed, owner.toByteArray()), programId).address
    }

    companion object {

        val systemProgramId: PublicKey = Program.Id.system

        private val configSeed = "config".toByteArray()
        private val vaultSeed = "vault".toByteArray()

        val MAINNET = GachaVaultProgram(PublicKey("AQEdKVxXZ8UCVP9WNEoiVgnCMpDy5JcQgbSnvVU5sbLk"))
        val DEVNET = GachaVaultProgram(PublicKey("FKWs2cd5E9Fi8t2Gqbq6SkgekL4MJwZgkRMrGFcPGVvt"))

        /** The deployment for [blockchain], `null` where the program is not deployed. */
        fun of(blockchain: Blockchain): GachaVaultProgram? = when (blockchain) {
            Blockchain.Solana -> MAINNET
            Blockchain.SolanaTestnet -> DEVNET
            else -> null
        }

        /**
         * `PDA([vault, SPL Token program, usdc_mint], ATokenGPvb...)` — the vault's USDC token account.
         *
         * The vault PDA is off the ed25519 curve, so the address needs a plain `findProgramAddress` with no on-curve
         * check — which is what [createAssociatedSolanaTokenAddress] does.
         *
         * Legacy [SolanaTokenProgram.ID.TOKEN], not `TOKEN_2022`: the program requires a legacy mint in its config,
         * otherwise `6021 UnsupportedMint`. Being a seed, the wrong one silently yields a different address, not an
         * error.
         */
        fun vaultUsdcAddress(vault: PublicKey, usdcMint: PublicKey): Result<PublicKey> =
            createAssociatedSolanaTokenAddress(
                account = vault,
                mint = usdcMint,
                tokenProgramId = SolanaTokenProgram.ID.TOKEN,
            )

        /**
         * Builds an 8-byte Anchor discriminator from the numbers as they appear in the IDL, so the literals can be
         * compared with the JSON without converting to signed bytes by hand.
         */
        fun discriminator(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
    }
}