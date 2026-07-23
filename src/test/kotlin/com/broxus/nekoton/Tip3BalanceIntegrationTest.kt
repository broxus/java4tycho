package com.broxus.nekoton

import java.math.BigDecimal
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertTrue

class Tip3BalanceIntegrationTest {
    @Test
    fun fetchesAndPrintsTokenBalance() {
        val root = Address.parse(TOKEN_ROOT_ADDRESS)
        val owner = Address.parse(TOKEN_OWNER_ADDRESS)
        val options = RpcClientOptions.defaults().copy(
            requestTimeout = Duration.ofSeconds(15),
        )

        ContractAbi.fromJson(TIP3_ABI).use { abi ->
            RpcClient.connect(listOf(RPC_ENDPOINT), options)
                .orTimeout(30, TimeUnit.SECONDS)
                .join()
                .use { rpc ->
                    val walletResult = rpc.runLocal(
                        abi = abi,
                        address = root,
                        functionName = "walletOf",
                        values = mapOf(
                            "answerId" to 0,
                            "owner" to owner,
                        ),
                        responsible = true,
                    ).orTimeout(30, TimeUnit.SECONDS).join()
                    assertTrue(
                        walletResult.isSuccessful(),
                        "walletOf failed with exit code ${walletResult.getExitCode()}",
                    )
                    val wallet = AbiValues.address(walletResult.getOutput()["walletAddress"])

                    val balanceResult = rpc.runLocal(
                        abi = abi,
                        address = wallet,
                        functionName = "balance",
                        values = mapOf("answerId" to 0),
                        responsible = true,
                    ).orTimeout(30, TimeUnit.SECONDS).join()
                    assertTrue(
                        balanceResult.isSuccessful(),
                        "balance failed with exit code ${balanceResult.getExitCode()}",
                    )
                    val rawBalance = AbiValues.bigInteger(balanceResult.getOutput()["balance"])
                    val tokenBalance = BigDecimal(rawBalance, TOKEN_DECIMALS)

                    println(
                        """
                        TIP-3 token balance:
                          root=$TOKEN_ROOT_ADDRESS
                          owner=$TOKEN_OWNER_ADDRESS
                          wallet=${wallet.toRaw()}
                          rawBalance=$rawBalance
                          tokenBalance=$tokenBalance
                        """.trimIndent(),
                    )
                }
        }
    }

    private companion object {
        const val RPC_ENDPOINT = "https://rpc-testnet.tychoprotocol.com/"
        const val TOKEN_ROOT_ADDRESS =
            "0:d9f7bbf217bcf0e7ee418713c5383478187875099129690b25f1b93f0d0d010d"
        const val TOKEN_OWNER_ADDRESS =
            "0:35720afd71fbbbf391d275d2cd70534fdd029f56fce4504c281f646ccfc0642c"
        const val TOKEN_DECIMALS = 9
        const val TIP3_ABI = """
            {
              "version": "2.2",
              "header": [],
              "functions": [
                {
                  "name": "walletOf",
                  "inputs": [
                    {"name": "answerId", "type": "uint32"},
                    {"name": "owner", "type": "address"}
                  ],
                  "outputs": [
                    {"name": "walletAddress", "type": "address"}
                  ]
                },
                {
                  "name": "balance",
                  "inputs": [
                    {"name": "answerId", "type": "uint32"}
                  ],
                  "outputs": [
                    {"name": "balance", "type": "uint128"}
                  ]
                }
              ],
              "events": [],
              "data": []
            }
        """
    }
}
