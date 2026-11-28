package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ID_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ID_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val SESSION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val ETAG = "\"7\""
private const val STAMP = "2026-11-12T10:00:00Z"
private const val SECRET_PASSWORD = "senha-provisoria-123"
private const val SECRET_PIN = "482916"

/** A fachada de acesso (usuários, perfis, catálogo de permissões e sessões) contra o `MockEngine`. */
class AccessFacadeTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                bodies += request.body.toByteArray().decodeToString()
                handler(request)
            },
        )

    private fun user(id: String = ID_1) =
        """{"active":true,"administrator":false,"createdAt":"$STAMP","hasPin":true,"id":"$id","login":"ana",
        "name":"Ana","passwordChangeRequired":false,"roles":[{"active":true,"id":"$ID_2","name":"Gerente"}],
        "updatedAt":"$STAMP"}"""

    private fun role(id: String = ID_1) =
        """{"active":true,"createdAt":"$STAMP","customized":false,"description":"d","grants":[
        {"limits":[{"key":"amount","max":"10.00","unlimited":false}],"permission":"billing.postings.create","scope":"ALL"}],
        "id":"$id","name":"Gerente","systemRole":false,"updatedAt":"$STAMP"}"""

    private fun permission(code: String = "iam.users.read") =
        """{"code":"$code","description":"d","limits":[],"module":"iam","scopes":["ALL"],"sensitive":false}"""

    private fun session(
        id: String = SESSION_ID,
        current: Boolean = false,
    ) = """{"createdAt":"$STAMP","current":$current,"deviceId":"dev","deviceName":"Balcão","expiresAt":"$STAMP",
        "id":"$id","lastSeenAt":"$STAMP"}"""

    private fun page(
        items: List<String>,
        next: String?,
    ) = """{"items":[${items.joinToString(",")}]${next?.let { ""","nextCursor":"$it"""" }.orEmpty()}}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = ETAG,
    ): HttpResponseData =
        if (etag == null) json(body, HttpStatusCode.OK) else json(body, HttpStatusCode.OK, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun roleInput(limit: LimitInput = LimitInput("amount", "10.00", false)) =
        RoleInput("Gerente", "", listOf(GrantInput("billing.postings.create", "ALL", listOf(limit))))

    @Test
    fun listsReadEveryPage() =
        runTest {
            core { request ->
                val path = request.url.encodedPath
                val second = request.url.parameters["cursor"] == "c2"
                val item =
                    when {
                        path.endsWith("/permissions") -> permission()
                        path.endsWith("/roles") -> role()
                        path.endsWith("/sessions") -> session()
                        else -> user()
                    }
                json(page(listOf(item), if (second) null else "c2"))
            }.use { core ->
                assertEquals(2, core.access.users().size)
                assertEquals(2, core.access.roles().size)
                assertEquals(2, core.access.permissions().size)
                assertEquals(2, core.access.mySessions().size)
                assertEquals(2, core.access.userSessions(ID_1).size)
            }
            assertEquals(10, requests.size)
            requests.forEach { assertEquals("200", it.url.parameters["limit"]) }
            assertTrue(requests.any { it.url.encodedPath.endsWith("/users/$ID_1/sessions") })
        }

    @Test
    fun readOneCarriesTheEtag() =
        runTest {
            core { request ->
                val body = if (request.url.encodedPath.contains("/roles/")) role() else user()
                versioned(body, if (request.url.encodedPath.contains("/roles/")) "\"9\"" else ETAG)
            }.use { core ->
                val user = core.access.user(ID_1)
                assertEquals(ETAG, user.etag)
                assertEquals("ana", user.value.login)
                val role = core.access.role(ID_1)
                assertEquals("\"9\"", role.etag)
                assertEquals("Gerente", role.value.name)
            }
            core { versioned(user(), etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.access.user(ID_1) }
            }
            core { versioned(role(), etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.access.role(ID_1) }
            }
        }

    @Test
    fun updateRoleSendsTheWholeGrantSet() =
        runTest {
            val input =
                RoleInput(
                    "Gerente",
                    "",
                    listOf(
                        GrantInput("billing.postings.create", "ALL", listOf(LimitInput("amount", "10.00", false))),
                        GrantInput(
                            "rates.prices.override",
                            "OWN",
                            listOf(LimitInput("percent", null, true), LimitInput("amount", "0", false)),
                        ),
                    ),
                )
            core { versioned(role(), "\"8\"") }.use { core ->
                val response = core.access.updateRole(ID_1, input, ETAG).run(null)
                assertEquals("\"8\"", response.etag)
                assertEquals(ID_1, response.value.id.toString())
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertTrue(request.url.encodedPath.endsWith("/roles/$ID_1"))
            assertEquals(ETAG, request.headers[HttpHeaders.IfMatch])
            val body = lastBody()
            assertEquals("Gerente", body.getValue("name").jsonPrimitive.content)
            assertEquals("", body.getValue("description").jsonPrimitive.content)
            val grants = body.getValue("grants").jsonArray.map { it.jsonObject }
            assertEquals(2, grants.size)
            assertEquals("billing.postings.create", grants[0].getValue("permission").jsonPrimitive.content)
            assertEquals("ALL", grants[0].getValue("scope").jsonPrimitive.content)
            val first =
                grants[0]
                    .getValue("limits")
                    .jsonArray
                    .single()
                    .jsonObject
            assertEquals("amount", first.getValue("key").jsonPrimitive.content)
            assertEquals("10.00", first.getValue("max").jsonPrimitive.content)
            assertFalse("unlimited" in first.keys, "com max, sem unlimited")
            assertEquals("OWN", grants[1].getValue("scope").jsonPrimitive.content)
            val limits = grants[1].getValue("limits").jsonArray.map { it.jsonObject }
            assertEquals(2, limits.size)
            assertTrue(limits[0].getValue("unlimited").jsonPrimitive.boolean)
            assertFalse("max" in limits[0].keys, "com unlimited, sem max")
            assertEquals("0", limits[1].getValue("max").jsonPrimitive.content)
            assertFalse("unlimited" in limits[1].keys)

            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.access.updateRole(ID_1, input, ETAG).run(null) }
            }
        }

    @Test
    fun limitInputRequiresExactlyOneOfMaxAndUnlimited() {
        assertFailsWith<IllegalArgumentException> { LimitInput("amount", "1", true) }
        assertFailsWith<IllegalArgumentException> { LimitInput("amount", null, false) }
        LimitInput("amount", "1", false)
        LimitInput("amount", null, true)
    }

    @Test
    fun setRolesAndUpdateUserSendIfMatch() =
        runTest {
            core { versioned(user(), "\"8\"") }.use { core ->
                val roles = core.access.setUserRoles(ID_1, emptyList(), ETAG).run(null)
                assertEquals("\"8\"", roles.etag)
                val name = core.access.updateUserName(ID_1, "Ana Souza", "\"8\"").run(null)
                assertEquals("\"8\"", name.etag)
                assertEquals("ana", name.value.login)
            }
            assertEquals(HttpMethod.Put, requests[0].method)
            assertTrue(requests[0].url.encodedPath.endsWith("/users/$ID_1/roles"))
            assertEquals(ETAG, requests[0].headers[HttpHeaders.IfMatch])
            val roleIds =
                Json
                    .parseToJsonElement(bodies[0])
                    .jsonObject
                    .getValue("roleIds")
                    .jsonArray
            assertTrue(roleIds.isEmpty(), "o conjunto vazio vai explícito")
            assertTrue(requests[1].url.encodedPath.endsWith("/users/$ID_1"))
            assertEquals("\"8\"", requests[1].headers[HttpHeaders.IfMatch])
            val body = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals(setOf("name"), body.keys)
            assertEquals("Ana Souza", body.getValue("name").jsonPrimitive.content)
        }

    @Test
    fun createUserSendsOptionalPinAsNullAndRoleIdsExplicitly() =
        runTest {
            core { json(user()) }.use { core ->
                core.access.createUser(CreateUserInput("ana", "Ana", SECRET_PASSWORD, null, emptyList())).run(null)
                val withPin = CreateUserInput("ana", "Ana", SECRET_PASSWORD, SECRET_PIN, listOf(ID_2))
                core.access.createUser(withPin).run(null)
            }
            val first = Json.parseToJsonElement(bodies[0]).jsonObject
            assertTrue("pin" in first.keys, "o PIN ausente vai, não é omitido")
            assertEquals(JsonNull, first.getValue("pin"))
            assertTrue(first.getValue("roleIds").jsonArray.isEmpty())
            assertEquals("ana", first.getValue("login").jsonPrimitive.content)
            val second = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals(SECRET_PIN, second.getValue("pin").jsonPrimitive.content)
            assertEquals(
                ID_2,
                second
                    .getValue("roleIds")
                    .jsonArray
                    .single()
                    .jsonPrimitive.content,
            )
            assertNull(requests[0].headers["Idempotency-Key"])
        }

    @Test
    fun sensitiveWritesAreApprovable() =
        runTest {
            val problem =
                """{"code":"APPROVAL_REQUIRED","detail":"d","action":"iam.sensitive",
                "permission":"iam.users.manage","resourceRef":"iam:$ID_1"}"""
            core { request ->
                val path = request.url.encodedPath
                when {
                    request.headers["X-Approval-Token"] == null -> {
                        json(problem, HttpStatusCode.Forbidden)
                    }

                    path.endsWith("/password") || path.endsWith("/pin") -> {
                        respond(ByteArray(0), HttpStatusCode.NoContent)
                    }

                    path.contains("/users/") || path.endsWith("/users") -> {
                        json(user())
                    }

                    else -> {
                        json(role())
                    }
                }
            }.use { core ->
                val access = core.access
                val bare = CreateUserInput("ana", "Ana", SECRET_PASSWORD, null, emptyList())
                val actions: Map<String, ApprovableAction<*>> =
                    mapOf(
                        "createRole" to access.createRole(roleInput()),
                        "updateRole" to access.updateRole(ID_1, roleInput(), ETAG),
                        "duplicateRole" to access.duplicateRole(ID_1, "Cópia", null),
                        "deactivateRole" to access.deactivateRole(ID_1),
                        "reactivateRole" to access.reactivateRole(ID_1),
                        "createUser" to access.createUser(bare),
                        "updateUserName" to access.updateUserName(ID_1, "Ana", ETAG),
                        "setUserRoles" to access.setUserRoles(ID_1, listOf(ID_2), ETAG),
                        "deactivateUser" to access.deactivateUser(ID_1),
                        "reactivateUser" to access.reactivateUser(ID_1),
                        "resetPassword" to access.resetPassword(ID_1, PasswordReset(SECRET_PASSWORD)),
                        "resetPin" to access.resetPin(ID_1, PinReset(SECRET_PIN)),
                    )
                assertEquals(12, actions.size)
                actions.forEach { (name, action) ->
                    assertFailsWith<ApiError.ApprovalRequired>(name) { action.run(null) }
                    action.run("tok")
                }
            }
            assertEquals(24, requests.size)
            requests.forEach { assertNull(it.headers["Idempotency-Key"], "nenhuma escrita leva chave") }
            assertEquals(12, requests.count { it.headers["X-Approval-Token"] == "tok" })
        }

    @Test
    fun revokeSessionsReturnUnit() =
        runTest {
            core { respond(ByteArray(0), HttpStatusCode.NoContent) }.use { core ->
                core.access.revokeMySession(SESSION_ID)
                core.access.revokeUserSession(ID_1, SESSION_ID)
                assertFailsWith<IllegalArgumentException> { core.access.revokeMySession("nao-e-uuid") }
                assertFailsWith<IllegalArgumentException> { core.access.revokeUserSession("x", SESSION_ID) }
                assertFailsWith<IllegalArgumentException> { core.access.revokeUserSession(ID_1, "x") }
                assertFailsWith<IllegalArgumentException> { core.access.user("x") }
                assertFailsWith<IllegalArgumentException> { core.access.userSessions("x") }
                assertFailsWith<IllegalArgumentException> { core.access.deactivateUser("x") }
            }
            assertEquals(2, requests.size, "o id inválido não chega à rede")
            assertEquals(HttpMethod.Post, requests[0].method)
            assertTrue(requests[0].url.encodedPath.endsWith("/auth/sessions/$SESSION_ID/revoke"))
            assertTrue(requests[1].url.encodedPath.endsWith("/users/$ID_1/sessions/$SESSION_ID/revoke"))
        }

    @Test
    fun secretInputsAreMaskedInToString() {
        val shown =
            listOf(
                CreateUserInput("ana", "Ana", SECRET_PASSWORD, SECRET_PIN, listOf(ID_2)).toString(),
                CreateUserInput("ana", "Ana", SECRET_PASSWORD, null, emptyList()).toString(),
                PasswordReset(SECRET_PASSWORD).toString(),
                PinReset(SECRET_PIN).toString(),
            )
        shown.forEach {
            assertFalse(SECRET_PASSWORD in it, it)
            assertFalse(SECRET_PIN in it, it)
        }
        assertTrue("login=ana" in shown[0])
    }
}
