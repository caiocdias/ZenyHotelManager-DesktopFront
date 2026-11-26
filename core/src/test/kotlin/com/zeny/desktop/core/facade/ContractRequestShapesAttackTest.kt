package com.zeny.desktop.core.facade

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Ataque ao leitor do contrato do `PutBodyCompletenessTest`: ele nunca pode ler de menos sem lançar. Um YAML mínimo
 * com um `PUT` cujo schema mistura `$ref` ou `allOf` com `properties` irmãs tem de ser recusado, porque seguir só o
 * `$ref` perderia as irmãs e a comparação de chaves passaria com o campo omitido (ADR 0016).
 */
class ContractRequestShapesAttackTest {
    private fun contract(schema: String): List<String> =
        (
            """
            |openapi: 3.0.3
            |paths:
            |  /api/v1/things/{id}:
            |    put:
            |      operationId: updateThing
            |      requestBody:
            |        content:
            |          application/json:
            |            schema:
            |              ${'$'}ref: '#/components/schemas/ThingRequest'
            |components:
            |  schemas:
            |    Base:
            |      type: object
            |      properties:
            |        name:
            |          type: string
            |    ThingRequest:
            |
            """.trimMargin() + schema.trimEnd() + "\n"
        ).lines()

    @Test
    fun readerReadsAPlainObjectWithNestedRefAndItems() {
        val shape =
            ContractShapeReader(
                contract(
                    """
                    |      type: object
                    |      properties:
                    |        base:
                    |          ${'$'}ref: '#/components/schemas/Base'
                    |        tags:
                    |          type: array
                    |          items:
                    |            ${'$'}ref: '#/components/schemas/Base'
                    """.trimMargin(),
                ),
            ).putRequestOf("updateThing")

        val thing = assertIs<ContractShape.Object>(shape)
        assertEquals(setOf("base", "tags"), thing.properties.keys)
        assertEquals(setOf("name"), assertIs<ContractShape.Object>(thing.properties["base"]).properties.keys)
        val tags = assertIs<ContractShape.Items>(thing.properties["tags"])
        assertEquals(setOf("name"), assertIs<ContractShape.Object>(tags.item).properties.keys)
    }

    @Test
    fun readerRejectsRefWithSiblingPropertiesInsteadOfDroppingThem() {
        val reader =
            ContractShapeReader(
                contract(
                    """
                    |      ${'$'}ref: '#/components/schemas/Base'
                    |      properties:
                    |        extra:
                    |          type: string
                    """.trimMargin(),
                ),
            )

        val error = assertFailsWith<IllegalArgumentException> { reader.putRequestOf("updateThing") }
        assertTrue("properties irmãs" in error.message.orEmpty(), error.message)
    }

    @Test
    fun readerRejectsAllOfWithSiblingPropertiesInsteadOfDroppingThem() {
        val reader =
            ContractShapeReader(
                contract(
                    """
                    |      allOf:
                    |      - ${'$'}ref: '#/components/schemas/Base'
                    |      type: object
                    |      properties:
                    |        extra:
                    |          type: string
                    """.trimMargin(),
                ),
            )

        val error = assertFailsWith<IllegalArgumentException> { reader.putRequestOf("updateThing") }
        assertTrue("properties irmãs" in error.message.orEmpty(), error.message)
    }

    @Test
    fun readerKeepsAcceptingSingleRefAllOfWithNullable() {
        val shape =
            ContractShapeReader(
                contract(
                    """
                    |      type: object
                    |      properties:
                    |        base:
                    |          nullable: true
                    |          allOf:
                    |          - ${'$'}ref: '#/components/schemas/Base'
                    """.trimMargin(),
                ),
            ).putRequestOf("updateThing")

        val base = assertIs<ContractShape.Object>(shape).properties["base"]
        assertEquals(setOf("name"), assertIs<ContractShape.Object>(base).properties.keys)
    }
}
