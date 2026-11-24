package com.zeny.desktop.app.guests

import com.zeny.desktop.app.folio.FolioAccountSource
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CompanyEdit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val READ = "guests.companies.read"
private const val MANAGE = "guests.companies.manage"
private const val REHEARSAL = "ENSAIO E04"
private const val TIMEOUT_MILLIS = 60_000L
private const val POLL_MILLIS = 100L
private const val CNPJ_BASE_DIGITS = 12
private const val DIGITS = 10
private const val CNPJ_MODULUS = 11
private val CNPJ_FIRST_WEIGHTS = listOf(5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2)
private val CNPJ_SECOND_WEIGHTS = listOf(6) + CNPJ_FIRST_WEIGHTS
private const val INVALID_CNPJ = "11222333000182"

/**
 * Verificação das empresas da E04 contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection` real e pelos
 * estados reais da aba Empresas e da escolha do pagador: (1) o CNPJ inválido mostra o erro no campo e não cria, e
 * com um CNPJ fictício válido novo a empresa "ENSAIO E04 <sufixo>" aparece na busca por nome e por CNPJ; (2) editar
 * com um `ETag` velho (outra sessão alterou antes) mostra a mensagem do `412` e recarrega; (3) desativada, a empresa
 * some das opções de pagador e aparece no filtro "Desativadas", e reativada volta.
 *
 * **Escreve e não desfaz o cadastro**: cada teste deixa no servidor uma empresa fictícia "ENSAIO E04", e a empresa não
 * tem exclusão (a (3) a deixa reativada).
 *
 * Opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; se esse usuário não tiver `guests.companies.read` e `guests.companies.manage`, a
 * verificação vai com `ZENY_LIVE_ADMIN_LOGIN` e `ZENY_LIVE_ADMIN_PASSWORD` (ou `ZENY_LIVE_ADMIN_NEW_PASSWORD`). Nada da
 * empresa vai para a saída além dos ids: as conferências de dado são booleanas e as mensagens de falha são fixas.
 * Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveCompanyCheck' --rerun)`
 */
class LiveCompanyCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** Um usuário logado: o `core`, a conexão real e as permissões efetivas do `me`. */
    private class Actor(
        val core: ZenyCore,
        val connection: CoreConnection,
        val permissions: Set<String>,
    ) {
        val companies: CompanySource = checkNotNull(connection.companySource()) { "a conexão não tem empresas" }
        val payers: FolioAccountSource = checkNotNull(connection.folioAccountSource()) { "a conexão não tem contas" }
    }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_GUESTS") == "1", "sem ZENY_LIVE_GUESTS=1: verificação real pulada")
    }

    @Test
    fun invalidCnpjIsRefusedAndTheNewCompanyIsFoundByNameAndByCnpj() =
        withActor { actor, scope ->
            val name = rehearsalName()
            val form = CompanyFormState(actor.companies, null, actor.permissions, scope)
            form.field("legalName").onChange(name)
            form.field("cnpj").onChange(INVALID_CNPJ)
            form.save()
            assertEquals(CompanyText.BAD_CNPJ, form.field("cnpj").error, "o CNPJ inválido não mostrou o erro no campo")
            assertTrue(!form.busy && !form.saved, "o CNPJ inválido foi enviado")
            assertEquals(0, foundByName(actor, scope, name), "o CNPJ inválido criou a empresa")

            val cnpj = randomCnpj()
            form.field("cnpj").onChange(cnpj)
            form.save()
            awaitUntil("o cadastro") { form.saved || form.message != null }
            assertTrue(form.saved, "o cadastro com CNPJ válido não concluiu")
            println("LiveCompanyCheck: empresa cadastrada (CNPJ válido)")

            assertEquals(1, foundByName(actor, scope, name), "a empresa não apareceu na busca por nome")
            val byCnpj = CompanySearchState(actor.companies, actor.permissions, scope)
            byCnpj.cnpj = CompanyText.cnpj(cnpj)
            byCnpj.selectFilter(CompanyFilter.ALL)
            awaitUntil("a busca por CNPJ") { byCnpj.searched || byCnpj.error != null }
            assertEquals(1, byCnpj.results.size, "a busca por CNPJ não achou a empresa")
            println("LiveCompanyCheck: empresa ${byCnpj.results.single().id} achada por nome e por CNPJ")
        }

    @Test
    fun staleEtagShowsThePreconditionMessageAndRereads() =
        withActor { actor, scope ->
            val name = rehearsalName()
            val created = runBlocking { actor.companies.create(edit(name, randomCnpj())) }
            val id = created.company.id.toString()
            println("LiveCompanyCheck: empresa $id")

            val form = CompanyFormState(actor.companies, id, actor.permissions, scope)
            awaitUntil("a leitura da empresa") { !form.loading }
            assertNull(form.loadError, "a leitura da empresa falhou")

            // Outra sessão altera a empresa antes de esta salvar: o ETag que a tela guarda fica velho.
            runBlocking { actor.companies.update(created, edit(name, created.company.cnpj, phone = "11999990000")) }
            form.field("legalName").onChange("$name editada")
            form.save()
            awaitUntil("o salvamento") { !form.busy }

            assertEquals(CompanyText.STALE, form.message, "o 412 não mostrou a mensagem")
            assertEquals(name, form.field("legalName").text, "a empresa não foi recarregada com os dados do servidor")
            assertTrue(!form.saved, "salvou com o ETag velho")
            val stored = runBlocking { actor.companies.profile(id) }.company
            assertEquals(name, stored.legalName, "o ETag velho gravou a edição")
            println("LiveCompanyCheck: $id recusada com o ETag velho e recarregada")
        }

    @Test
    fun deactivatedCompanyLeavesThePayerOptionsAndShowsInTheInactiveFilter() =
        withActor { actor, scope ->
            val name = rehearsalName()
            val created = runBlocking { actor.companies.create(edit(name, randomCnpj())) }
            val id = created.company.id.toString()
            println("LiveCompanyCheck: empresa $id")
            assertTrue(isPayerOption(actor, name, id), "a empresa ativa não é opção de pagador")

            runBlocking { actor.companies.deactivate(id) }
            assertTrue(!isPayerOption(actor, name, id), "a empresa desativada continua opção de pagador")
            assertTrue(inFilter(actor, scope, name, CompanyFilter.INACTIVE, id), "não está em Desativadas")
            assertTrue(!inFilter(actor, scope, name, CompanyFilter.ACTIVE, id), "ainda está em Ativas")
            println("LiveCompanyCheck: $id desativada, fora do pagador")

            runBlocking { actor.companies.reactivate(id) }
            assertTrue(isPayerOption(actor, name, id), "a empresa reativada não voltou ao pagador")
            assertTrue(inFilter(actor, scope, name, CompanyFilter.ACTIVE, id), "não voltou a Ativas")
            println("LiveCompanyCheck: $id reativada, de volta ao pagador")
        }

    private fun isPayerOption(
        actor: Actor,
        name: String,
        id: String,
    ): Boolean = runBlocking { actor.payers.activeCompanyPage(name, null, 50) }.items.any { it.id == id }

    private fun inFilter(
        actor: Actor,
        scope: CoroutineScope,
        name: String,
        filter: CompanyFilter,
        id: String,
    ): Boolean {
        val search = CompanySearchState(actor.companies, actor.permissions, scope)
        search.name = name
        search.selectFilter(filter)
        awaitUntil("a busca") { search.searched || search.error != null }
        return search.results.any { it.id == id }
    }

    private fun foundByName(
        actor: Actor,
        scope: CoroutineScope,
        name: String,
    ): Int {
        val search = CompanySearchState(actor.companies, actor.permissions, scope)
        search.name = name
        search.selectFilter(CompanyFilter.ALL)
        awaitUntil("a busca por nome") { search.searched || search.error != null }
        return search.results.size
    }

    private fun CompanyFormState.field(name: String) = form.fields.first { it.name == name }

    private fun edit(
        name: String,
        cnpj: String,
        phone: String? = null,
    ) = CompanyEdit(
        legalName = name,
        tradeName = null,
        cnpj = cnpj,
        stateRegistration = null,
        municipalRegistration = null,
        email = null,
        billingEmail = null,
        phone = phone,
        contactName = null,
        creditLimit = null,
    )

    private fun rehearsalName() = "$REHEARSAL ${UUID.randomUUID().toString().take(8)}"

    /** Entra com quem pode ler e gravar empresas (a Recepção ou, sem a permissão, o administrador) e roda [body]. */
    private fun withActor(body: (Actor, CoroutineScope) -> Unit) {
        val opened = mutableListOf<Actor>()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            val actor =
                if (READ in viewer.permissions && MANAGE in viewer.permissions) {
                    viewer
                } else {
                    login("ZENY_LIVE_ADMIN_LOGIN", listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD"))
                        .also { opened += it }
                }
            assertTrue(READ in actor.permissions, "nenhum usuário da verificação tem $READ")
            assertTrue(MANAGE in actor.permissions, "nenhum usuário da verificação tem $MANAGE")
            body(actor, scope)
        } finally {
            scope.cancel()
            opened.forEach { actor ->
                runCatching { runBlocking { actor.connection.logout() } }
                actor.connection.close()
            }
        }
    }

    private fun awaitUntil(
        what: String,
        condition: () -> Boolean,
    ) {
        val reached =
            runBlocking {
                withTimeoutOrNull(TIMEOUT_MILLIS) {
                    while (!condition()) delay(POLL_MILLIS)
                    true
                }
            }
        assertNotNull(reached, "tempo esgotado esperando $what")
    }

    private fun login(
        loginVariable: String,
        passwordVariables: List<String>,
    ): Actor {
        val url = ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida")
        val login = env(loginVariable)
        val passwords = passwordVariables.mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${passwordVariables.first()} para a verificação real")
        for (password in passwords) {
            val core = ZenyCore(url, MemorySettings())
            val connection = CoreConnection(core)
            val actor =
                runCatching {
                    runBlocking {
                        connection.login(login, password)
                        Actor(core, connection, connection.me().permissions)
                    }
                }.getOrNull()
            if (actor != null) return actor
            connection.close()
        }
        fail("o login de $loginVariable foi recusado")
    }

    /** Um CNPJ fictício válido novo: 12 dígitos sorteados (não todos iguais) e os dois dígitos verificadores. */
    private fun randomCnpj(): String {
        while (true) {
            val base = List(CNPJ_BASE_DIGITS) { Random.nextInt(DIGITS) }
            if (base.distinct().size == 1) continue
            val first = checkDigit(base, CNPJ_FIRST_WEIGHTS)
            val second = checkDigit(base + first, CNPJ_SECOND_WEIGHTS)
            return base.joinToString("") + first + second
        }
    }

    private fun checkDigit(
        digits: List<Int>,
        weights: List<Int>,
    ): Int {
        val rest = digits.zip(weights).sumOf { (digit, weight) -> digit * weight } % CNPJ_MODULUS
        return if (rest < 2) 0 else CNPJ_MODULUS - rest
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
