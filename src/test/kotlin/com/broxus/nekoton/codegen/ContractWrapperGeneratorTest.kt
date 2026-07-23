package com.broxus.nekoton.codegen

import com.broxus.nekoton.ContractAbi
import com.broxus.nekoton.NekotonModelsTest
import java.nio.file.Files
import javax.tools.ToolProvider
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContractWrapperGeneratorTest {
    @Test
    fun emitsCompilableJavaRecordsAndMethods() {
        val directory = Files.createTempDirectory("nekoton-kotlin-generator-test-")
        ContractAbi.fromJson(NekotonModelsTest.TEST_ABI).use { abi ->
            val source = ContractWrapperGenerator.generate(
                abi,
                GeneratorConfig("com.example.contracts", "TokenContract", directory),
            )
            val text = source.readText()
            assertTrue(text.contains("record TransferInput(BigInteger amount, Address recipient)"))
            assertTrue(text.contains("Cell encodeTransferInternal"))
            assertTrue(text.contains("TransferOutput decodeTransferOutput"))

            val classes = directory.resolve("classes")
            Files.createDirectories(classes)
            val compiler = ToolProvider.getSystemJavaCompiler()
            val result = compiler.run(
                null,
                null,
                null,
                "--release",
                "21",
                "-classpath",
                System.getProperty("java.class.path"),
                "-d",
                classes.toString(),
                source.toString(),
            )
            assertEquals(0, result, "generated Java source did not compile")
        }
    }
}
