package com.tangem.blockchain.blockchains.xlayer

import com.google.common.truth.Truth
import com.tangem.blockchain.externallinkprovider.TxExploreState
import com.tangem.blockchain.externallinkprovider.providers.XLayerExternalLinkProvider
import com.tangem.blockchain.nft.models.NFTAsset
import org.junit.Test
import java.math.BigInteger

internal class XLayerExternalLinkProviderTest {

    @Test
    fun `XLayerExternalLinkProvider mainnet generates wallet token transaction and NFT URLs`() {
        val provider = XLayerExternalLinkProvider(isTestnet = false)

        Truth.assertThat(provider.explorerUrl(walletAddress = WALLET_ADDRESS, contractAddress = null))
            .isEqualTo("https://web3.okx.com/explorer/x-layer/evm/address/$WALLET_ADDRESS")
        Truth.assertThat(provider.explorerUrl(walletAddress = WALLET_ADDRESS, contractAddress = CONTRACT_ADDRESS))
            .isEqualTo("https://web3.okx.com/explorer/x-layer/evm/token/$CONTRACT_ADDRESS?address=$WALLET_ADDRESS")
        Truth.assertThat(provider.getExplorerTxUrl(TX_HASH))
            .isEqualTo(TxExploreState.Url("https://web3.okx.com/explorer/x-layer/evm/tx/$TX_HASH"))
        Truth.assertThat(
            provider.getNFTExplorerUrl(
                NFTAsset.Identifier.EVM(
                    tokenId = BigInteger.ONE,
                    tokenAddress = CONTRACT_ADDRESS,
                    contractType = NFTAsset.Identifier.EVM.ContractType.ERC721,
                ),
            ),
        ).isEqualTo("https://web3.okx.com/explorer/x-layer/evm/assets/$CONTRACT_ADDRESS/1")
        Truth.assertThat(provider.testNetTopUpUrl).isNull()
    }

    @Test
    fun `XLayerExternalLinkProvider testnet generates wallet and transaction URLs`() {
        val provider = XLayerExternalLinkProvider(isTestnet = true)

        Truth.assertThat(provider.explorerUrl(walletAddress = WALLET_ADDRESS, contractAddress = null))
            .isEqualTo("https://web3.okx.com/explorer/x-layer-testnet/address/$WALLET_ADDRESS")
        Truth.assertThat(provider.getExplorerTxUrl(TX_HASH))
            .isEqualTo(TxExploreState.Url("https://web3.okx.com/explorer/x-layer-testnet/tx/$TX_HASH"))
        Truth.assertThat(provider.testNetTopUpUrl).isEqualTo("https://web3.okx.com/xlayer/faucet")
    }

    private companion object {
        const val WALLET_ADDRESS = "0x3BbED2aAdBD84FAd82265E07d786F2184a671cb8"
        const val CONTRACT_ADDRESS = "0xe4a4592f1757e5d368f466490f40d6829510e73e"
        const val TX_HASH = "0x6e40fc9d80b51dc32d2054fd97efa50fa38fff773d0533b61680c120a898b498"
    }
}