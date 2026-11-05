package com.tangem.blockchain.blockchains.solana.solanaj.model;

import com.squareup.moshi.Json;

import org.p2p.solanaj.rpc.types.RpcResultObject;

import java.util.List;

public class SimulatedTransaction extends RpcResultObject {

    @Json(name = "value")
    private Value value;

    public Value getValue() {
        return value;
    }

    public static class Value {
        /** Null when the simulation succeeded; otherwise the node's error, e.g. {"InstructionError":[2,{"Custom":1}]}. */
        @Json(name = "err")
        private Object err;

        @Json(name = "logs")
        private List<String> logs;

        public Object getErr() {
            return err;
        }

        public List<String> getLogs() {
            return logs;
        }
    }
}
