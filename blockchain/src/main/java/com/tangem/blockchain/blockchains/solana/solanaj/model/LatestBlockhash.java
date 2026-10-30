package com.tangem.blockchain.blockchains.solana.solanaj.model;

import com.squareup.moshi.Json;

import org.p2p.solanaj.rpc.types.RpcResultObject;

public class LatestBlockhash extends RpcResultObject {

    @Json(name = "value")
    private Value value;

    public Value getValue() {
        return value;
    }

    public static class Value {
        @Json(name = "blockhash")
        private String blockhash;

        @Json(name = "lastValidBlockHeight")
        private long lastValidBlockHeight;

        public String getBlockhash() {
            return blockhash;
        }

        public long getLastValidBlockHeight() {
            return lastValidBlockHeight;
        }
    }
}
