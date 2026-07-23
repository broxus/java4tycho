package com.broxus.nekoton

import java.math.BigDecimal
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ContractStateIntegrationTest {
    @Test
    fun fetchesContractStateAndChecksNativeTokenBalance() {
        val address = Address.parse(CONTRACT_ADDRESS)
        val options = RpcClientOptions.defaults().copy(
            requestTimeout = Duration.ofSeconds(15),
        )

        RpcClient.connect(listOf(RPC_ENDPOINT), options)
            .orTimeout(30, TimeUnit.SECONDS)
            .join()
            .use { rpc ->
                rpc.getContractState(address)
                    .orTimeout(30, TimeUnit.SECONDS)
                    .join()
                    .use { state ->
                        val account = state.getAccount().orElse(null)
                        val rawBalance = account?.getBalance()
                        val tokenBalance = rawBalance?.let { BigDecimal(it, NATIVE_TOKEN_DECIMALS) }
                        val lastTransactionLogicalTime =
                            state.getLastTransactionLogicalTime().map { it.toString() }.orElse(null)
                        val lastTransactionHash = state.getLastTransactionHash()
                            .map { HexFormat.of().formatHex(it) }
                            .orElse(null)

                        println(
                            """
                            Contract state response:
                              endpoint=$RPC_ENDPOINT
                              address=$CONTRACT_ADDRESS
                              kind=${state.getKind()}
                              generationLogicalTime=${state.getGenerationLogicalTime()}
                              generationTime=${state.getGenerationTime()}
                              lastTransactionLogicalTime=$lastTransactionLogicalTime
                              lastTransactionHash=$lastTransactionHash
                              accountStatus=${account?.getStatus()}
                              rawBalance=$rawBalance
                              tokenBalance=$tokenBalance
                            """.trimIndent(),
                        )

                        assertEquals(ContractStateKind.EXISTS, state.getKind())
                        assertEquals(EXPECTED_TOKEN_BALANCE, assertNotNull(tokenBalance))
                    }
            }
    }

    private companion object {
        const val RPC_ENDPOINT = "https://rpc-testnet.tychoprotocol.com/"
        const val CONTRACT_ADDRESS =
            "0:cb140fcdcb3c035ccbdc85589d82882262738c76d78aedeb0e006a61cdce2335"
        const val NATIVE_TOKEN_DECIMALS = 9
        val EXPECTED_TOKEN_BALANCE = BigDecimal("889.763990926")
    }
}
