package com.broxus.nekoton

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NekotonModelsTest {
    @Test
    fun addressCellAndCryptoRoundtrip() {
        val address = Address.of(0, ByteArray(32))
        assertEquals("0:${"00".repeat(32)}", address.toRaw())
        assertEquals(address, Address.parse(address.toBase64()))

        Cell.empty().use { cell ->
            assertEquals(0, cell.getBitLength())
            assertEquals(0, cell.getReferenceCount())
            Cell.fromBoc(cell.toBoc()).use { decoded ->
                assertContentEquals(cell.getRepresentationHash(), decoded.getRepresentationHash())
            }
        }

        KeyPair.fromSecretKey(ByteArray(32) { 7 }).use { keyPair ->
            val data = "nekoton-kotlin".encodeToByteArray()
            val signature = keyPair.sign(data)
            assertTrue(keyPair.verify(data, signature))
            assertFalse(keyPair.verify("changed".encodeToByteArray(), signature))
        }
    }

    @Test
    fun abiInternalInputRoundtrip() {
        ContractAbi.fromJson(TEST_ABI).use { abi ->
            assertEquals("2.4", abi.getVersion())
            assertEquals(listOf("transfer"), abi.getFunctions().map(AbiFunction::name))
            assertEquals(listOf("transferred"), abi.getEvents().map(AbiEvent::name))

            val values = mapOf(
                "amount" to BigInteger.valueOf(42),
                "recipient" to Address.of(0, ByteArray(32)),
            )
            abi.encodeInternalInput("transfer", values).use { body ->
                val decoded = abi.decodeInternalInput("transfer", body)
                assertEquals("42", decoded["amount"])
                assertEquals("0:${"00".repeat(32)}", decoded["recipient"])
            }
        }
    }

    companion object {
        const val TEST_ABI = """{
            "version": "2.4",
            "header": ["time", "expire"],
            "functions": [{
                "name": "transfer",
                "inputs": [
                    {"name": "amount", "type": "uint128"},
                    {"name": "recipient", "type": "address"}
                ],
                "outputs": [{"name": "accepted", "type": "bool"}]
            }],
            "events": [{
                "name": "transferred",
                "inputs": [{"name": "amount", "type": "uint128"}]
            }],
            "data": []
        }"""
    }
}
