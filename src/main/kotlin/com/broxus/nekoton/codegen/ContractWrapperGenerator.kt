package com.broxus.nekoton.codegen

import com.broxus.nekoton.AbiValues
import com.broxus.nekoton.Address
import com.broxus.nekoton.Cell
import com.broxus.nekoton.ContractAbi
import com.broxus.nekoton.EncodedMessage
import com.broxus.nekoton.KeyPair
import com.broxus.nekoton.NekotonException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.palantir.javapoet.ArrayTypeName
import com.palantir.javapoet.ClassName
import com.palantir.javapoet.CodeBlock
import com.palantir.javapoet.FieldSpec
import com.palantir.javapoet.JavaFile
import com.palantir.javapoet.MethodSpec
import com.palantir.javapoet.ParameterizedTypeName
import com.palantir.javapoet.TypeName
import com.palantir.javapoet.TypeSpec
import java.math.BigInteger
import java.nio.file.Path
import java.time.Instant
import java.util.LinkedHashMap
import java.util.Locale
import java.util.Objects
import java.util.Optional
import javax.lang.model.element.Modifier

data class GeneratorConfig(
    val packageName: String,
    val className: String,
    val outputDirectory: Path,
)

object ContractWrapperGenerator {
    private val mapper = ObjectMapper()
    private val keywords = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
        "class", "const", "continue", "default", "do", "double", "else", "enum",
        "extends", "final", "finally", "float", "for", "goto", "if", "implements",
        "import", "instanceof", "int", "interface", "long", "native", "new", "package",
        "private", "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try",
        "void", "volatile", "while", "true", "false", "null", "record", "sealed", "var",
        "yield", "permits", "non-sealed", "when", "_",
    )

    @JvmStatic
    fun generate(abi: ContractAbi, config: GeneratorConfig): Path {
        validateConfig(config)
        val root = mapper.readTree(abi.getJson())
        val wrapper = TypeSpec.classBuilder(config.className)
            .addModifiers(Modifier.PUBLIC, Modifier.FINAL)
            .addField(
                FieldSpec.builder(ContractAbi::class.java, "abi", Modifier.PRIVATE, Modifier.FINAL)
                    .build(),
            )
            .addMethod(
                MethodSpec.constructorBuilder()
                    .addModifiers(Modifier.PUBLIC)
                    .addParameter(ContractAbi::class.java, "abi")
                    .addStatement("this.abi = \$T.requireNonNull(abi, \$S)", Objects::class.java, "abi")
                    .build(),
            )
            .addMethod(
                MethodSpec.methodBuilder("getAbi")
                    .addModifiers(Modifier.PUBLIC)
                    .returns(ContractAbi::class.java)
                    .addStatement("return abi")
                    .build(),
            )

        val generatedNames = mutableSetOf<String>()
        root.path("functions").forEach { function ->
            addFunction(wrapper, function, generatedNames)
        }
        root.path("events").forEach { event ->
            addEvent(wrapper, event, generatedNames)
        }

        return JavaFile.builder(config.packageName, wrapper.build())
            .indent("    ")
            .build()
            .writeToPath(config.outputDirectory)
    }

    private fun addFunction(
        wrapper: TypeSpec.Builder,
        function: JsonNode,
        generatedNames: MutableSet<String>,
    ) {
        val abiName = requiredText(function, "name")
        val suffix = typeIdentifier(abiName)
        requireGeneratedName(generatedNames, suffix, abiName)
        val inputs = parameters(function.path("inputs"))
        val outputs = parameters(function.path("outputs"))
        val inputName = "${suffix}Input"
        val outputName = "${suffix}Output"

        if (inputs.isNotEmpty()) wrapper.addType(record(inputName, inputs))
        if (outputs.isNotEmpty()) wrapper.addType(record(outputName, outputs))
        wrapper.addMethod(encodeInternal(abiName, suffix, inputName, inputs))
        wrapper.addMethod(encodeExternal(abiName, suffix, inputName, inputs))
        wrapper.addMethod(decode("decode${suffix}Input", abiName, inputName, inputs, false))
        if (outputs.isNotEmpty()) {
            wrapper.addMethod(decode("decode${suffix}Output", abiName, outputName, outputs, true))
        }
    }

    private fun addEvent(
        wrapper: TypeSpec.Builder,
        event: JsonNode,
        generatedNames: MutableSet<String>,
    ) {
        val abiName = requiredText(event, "name")
        val suffix = typeIdentifier(abiName)
        requireGeneratedName(generatedNames, "event$suffix", abiName)
        val inputs = parameters(event.path("inputs"))
        val resultName = "${suffix}Event"
        if (inputs.isNotEmpty()) wrapper.addType(record(resultName, inputs))
        wrapper.addMethod(decode("decode${suffix}Event", abiName, resultName, inputs, null))
    }

    private fun record(name: String, parameters: List<AbiField>): TypeSpec {
        val constructor = MethodSpec.constructorBuilder()
            .addModifiers(Modifier.PUBLIC)
        parameters.forEach { field -> constructor.addParameter(field.type.typeName(), field.javaName) }
        return TypeSpec.recordBuilder(name)
            .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
            .recordConstructor(constructor.build())
            .build()
    }

    private fun encodeInternal(
        abiName: String,
        suffix: String,
        inputName: String,
        inputs: List<AbiField>,
    ): MethodSpec {
        val method = MethodSpec.methodBuilder("encode${suffix}Internal")
            .addModifiers(Modifier.PUBLIC)
            .returns(Cell::class.java)
        if (inputs.isNotEmpty()) method.addParameter(ClassName.bestGuess(inputName), "input")
        method.addCode(values(inputs))
        return method.addStatement("return abi.encodeInternalInput(\$S, values)", abiName).build()
    }

    private fun encodeExternal(
        abiName: String,
        suffix: String,
        inputName: String,
        inputs: List<AbiField>,
    ): MethodSpec {
        val method = MethodSpec.methodBuilder("encode${suffix}External")
            .addModifiers(Modifier.PUBLIC)
            .returns(EncodedMessage::class.java)
        if (inputs.isNotEmpty()) method.addParameter(ClassName.bestGuess(inputName), "input")
        method.addParameter(Address::class.java, "destination")
            .addParameter(KeyPair::class.java, "keyPair")
            .addParameter(Instant::class.java, "time")
            .addParameter(Instant::class.java, "expireAt")
            .addCode(values(inputs))
            .addStatement(
                "return abi.encodeExternalMessage(\$S, values, destination, keyPair, time, expireAt, null, false)",
                abiName,
            )
        return method.build()
    }

    private fun values(inputs: List<AbiField>): CodeBlock {
        val code = CodeBlock.builder()
            .addStatement("\$T<String, Object> values = new \$T<>()", Map::class.java, LinkedHashMap::class.java)
        inputs.forEach { field ->
            code.addStatement("values.put(\$S, input.\$L())", field.abiName, field.javaName)
        }
        return code.build()
    }

    private fun decode(
        methodName: String,
        abiName: String,
        resultName: String,
        fields: List<AbiField>,
        output: Boolean?,
    ): MethodSpec {
        val result = if (fields.isEmpty()) TypeName.VOID.box() else ClassName.bestGuess(resultName)
        val method = MethodSpec.methodBuilder(methodName)
            .addModifiers(Modifier.PUBLIC)
            .returns(result)
            .addParameter(Cell::class.java, "body")
        val call = when (output) {
            true -> "decodeOutput"
            false -> "decodeInternalInput"
            null -> "decodeEvent"
        }
        if (fields.isEmpty()) {
            return method.addStatement("abi.\$L(\$S, body)", call, abiName)
                .addStatement("return null")
                .build()
        }
        method.addStatement("\$T<String, ?> values = abi.\$L(\$S, body)", Map::class.java, call, abiName)
        val constructor = CodeBlock.builder().add("return new \$L(\n", resultName).indent()
        fields.forEachIndexed { index, field ->
            constructor.add("\$L", field.type.decode(CodeBlock.of("values.get(\$S)", field.abiName)))
            constructor.add(if (index == fields.lastIndex) "\n" else ",\n")
        }
        constructor.unindent().add(")")
        return method.addStatement(constructor.build()).build()
    }

    private fun parameters(node: JsonNode): List<AbiField> = node.mapIndexed { index, value ->
        val abiName = requiredText(value, "name")
        AbiField(
            abiName = abiName,
            javaName = valueIdentifier(abiName, index),
            type = AbiType.parse(requiredText(value, "type")),
        )
    }.also { fields ->
        val duplicate = fields.groupBy(AbiField::javaName).entries.firstOrNull { it.value.size > 1 }
        if (duplicate != null) {
            throw NekotonException("ABI fields produce duplicate Java name: ${duplicate.key}")
        }
    }

    private fun requiredText(node: JsonNode, field: String): String =
        node.path(field).takeIf(JsonNode::isTextual)?.asText()
            ?: throw NekotonException("ABI entry is missing string field '$field'")

    private fun validateConfig(config: GeneratorConfig) {
        require(config.packageName.split('.').all(::isJavaIdentifier)) {
            "packageName must contain valid Java identifiers"
        }
        require(isJavaIdentifier(config.className)) { "className must be a valid Java identifier" }
    }

    private fun requireGeneratedName(names: MutableSet<String>, name: String, abiName: String) {
        if (!names.add(name.lowercase(Locale.ROOT))) {
            throw NekotonException("ABI name '$abiName' collides after Java name conversion")
        }
    }

    private fun typeIdentifier(value: String): String {
        val parts = value.split(Regex("""[^A-Za-z0-9]+"""))
            .filter(String::isNotEmpty)
        val joined = parts.joinToString("") { part ->
            part.replaceFirstChar { character -> character.uppercaseChar() }
        }.ifEmpty { "Value" }
        return if (joined.first().isDigit()) "Value$joined" else joined
    }

    private fun valueIdentifier(value: String, index: Int): String {
        val parts = value.split(Regex("""[^A-Za-z0-9]+"""))
            .filter(String::isNotEmpty)
        val joined = parts.mapIndexed { partIndex, part ->
            if (partIndex == 0) {
                part.replaceFirstChar { character -> character.lowercaseChar() }
            } else {
                part.replaceFirstChar { character -> character.uppercaseChar() }
            }
        }.joinToString("").ifEmpty { "value$index" }
        val identifier = if (joined.first().isDigit()) "value$joined" else joined
        return if (identifier in keywords) "${identifier}Value" else identifier
    }

    private fun isJavaIdentifier(value: String): Boolean =
        value.isNotEmpty() && value !in keywords && Character.isJavaIdentifierStart(value.first()) &&
            value.drop(1).all(Character::isJavaIdentifierPart)
}

private data class AbiField(
    val abiName: String,
    val javaName: String,
    val type: AbiType,
)

private sealed interface AbiType {
    fun typeName(): TypeName

    fun decode(value: CodeBlock): CodeBlock

    data class Scalar(val kind: ScalarKind) : AbiType {
        override fun typeName(): TypeName = kind.type

        override fun decode(value: CodeBlock): CodeBlock =
            CodeBlock.of("\$T.\$L(\$L)", AbiValues::class.java, kind.decoder, value)
    }

    data class Array(val value: AbiType) : AbiType {
        override fun typeName(): TypeName = ParameterizedTypeName.get(
            ClassName.get(List::class.java),
            value.typeName().box(),
        )

        override fun decode(value: CodeBlock): CodeBlock = CodeBlock.of(
            "\$T.list(\$L, item -> \$L)",
            AbiValues::class.java,
            value,
            this.value.decode(CodeBlock.of("item")),
        )
    }

    data class OptionalValue(val value: AbiType) : AbiType {
        override fun typeName(): TypeName = ParameterizedTypeName.get(
            ClassName.get(Optional::class.java),
            value.typeName().box(),
        )

        override fun decode(value: CodeBlock): CodeBlock = CodeBlock.of(
            "\$T.optional(\$L, item -> \$L)",
            AbiValues::class.java,
            value,
            this.value.decode(CodeBlock.of("item")),
        )
    }

    data object Structured : AbiType {
        override fun typeName(): TypeName = ParameterizedTypeName.get(
            ClassName.get(Map::class.java),
            ClassName.get(String::class.java),
            ClassName.get(Any::class.java),
        )

        override fun decode(value: CodeBlock): CodeBlock =
            CodeBlock.of("\$T.map(\$L)", AbiValues::class.java, value)
    }

    companion object {
        fun parse(value: String): AbiType {
            val value = value.trim()
            if (value.endsWith("]")) {
                val start = value.lastIndexOf('[')
                if (start > 0) return Array(parse(value.substring(0, start)))
            }
            unwrap(value, "optional")?.let { return OptionalValue(parse(it)) }
            unwrap(value, "ref")?.let { return parse(it) }
            if (value.startsWith("map(")) return Structured
            if (value == "tuple") return Structured
            return Scalar(ScalarKind.from(value))
        }

        private fun unwrap(value: String, name: String): String? =
            value.takeIf { it.startsWith("$name(") && it.endsWith(')') }
                ?.substring(name.length + 1, value.length - 1)
    }
}

private enum class ScalarKind(
    val type: TypeName,
    val decoder: String,
) {
    INTEGER(ClassName.get(BigInteger::class.java), "bigInteger"),
    BOOLEAN(TypeName.BOOLEAN, "booleanValue"),
    STRING(ClassName.get(String::class.java), "stringValue"),
    ADDRESS(ClassName.get(Address::class.java), "address"),
    CELL(ClassName.get(Cell::class.java), "cell"),
    BYTES(ArrayTypeName.of(TypeName.BYTE), "bytes"),
    FIXED_BYTES(ArrayTypeName.of(TypeName.BYTE), "fixedBytes"),
    UNKNOWN(ClassName.get(Any::class.java), "identity");

    companion object {
        fun from(type: String): ScalarKind = when {
            type.startsWith("uint") || type.startsWith("int") || type.startsWith("varuint") ||
                type.startsWith("varint") || type == "gram" || type == "token" -> INTEGER
            type == "bool" -> BOOLEAN
            type == "string" -> STRING
            type == "address" || type == "address_std" -> ADDRESS
            type == "cell" -> CELL
            type == "bytes" -> BYTES
            type.startsWith("fixedbytes") -> FIXED_BYTES
            else -> UNKNOWN
        }
    }
}
