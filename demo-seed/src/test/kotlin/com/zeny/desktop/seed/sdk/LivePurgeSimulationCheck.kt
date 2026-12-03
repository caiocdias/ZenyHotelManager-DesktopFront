package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AuditFilter
import com.zeny.desktop.core.facade.PurgeModes
import com.zeny.desktop.seed.cli.ParseResult
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.cli.SeedArgs
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.people.AdminSignIn
import com.zeny.desktop.seed.people.SignIn
import com.zeny.desktop.seed.people.shutDown
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val TAG = "LivePurgeSimulationCheck"
private const val MANAGER = "gerente"
private const val SIMULATE_ACTION = "guests.sensitive-data-purge.simulate"
private const val MAX_AUDIT_PAGES = 5
private const val HINT = "ZENY_LIVE_*_NEW_PASSWORD"

/**
 * Verificação ao vivo da simulação do expurgo (M8 E07) contra o `zeny-front` semeado: o Gerente (`gerente`) lê a
 * simulação (modo `SIMULATE`, prazo positivo, contagens coerentes), a Recepcionista é recusada com `403` e a consulta
 * do Gerente aparece na trilha (lida por ele ou, sem `audit.read`, pelo administrador). Só contagens vão para a saída;
 * nenhum segredo nem a resposta inteira.
 *
 * Só roda com `ZENY_LIVE_PURGE_SIMULATION=1` e as variáveis `ZENY_SEED_*` e `ZENY_LIVE_*` no ambiente (sem o opt-in,
 * pula). Comando, só num subshell: `(set -a; . <.server/seed-secrets.env>; . <.server/live-secrets.env>; set +a;
 * ZENY_LIVE_PURGE_SIMULATION=1 timeout 900 ./gradlew :demo-seed:test --tests '*LivePurgeSimulationCheck*' --rerun)`
 */
class LivePurgeSimulationCheck {
    private fun config(): SeedConfig {
        assumeTrue(System.getenv("ZENY_LIVE_PURGE_SIMULATION") == "1" && System.getenv("ZENY_SEED_SERVER") != null)
        val parsed = SeedArgs.parse(emptyList(), System.getenv())
        assertTrue(parsed is ParseResult.Ok, "variáveis ZENY_SEED_* incompletas")
        return parsed.config
    }

    private fun env(name: String): String = assertNotNull(System.getenv(name), "variável $name ausente")

    private suspend fun liveSession(
        config: SeedConfig,
        prefix: String,
    ): SdkSession =
        AdminSignIn(SdkSessionFactory(config.server)).open(
            env("ZENY_LIVE_${prefix}_LOGIN"),
            Secret(env("ZENY_LIVE_${prefix}_PASSWORD")),
            System.getenv("ZENY_LIVE_${prefix}_NEW_PASSWORD")?.let { Secret(it) },
            HINT,
        )

    /** Procura, nas primeiras páginas desde [since], uma entrada da simulação do usuário [userId]. */
    private suspend fun findEntry(
        core: ZenyCore,
        userId: String,
        since: Instant,
    ): Instant? {
        var cursor: String? = null
        var found: Instant? = null
        var pages = 0
        do {
            val page = core.audit.entries(AuditFilter(userId, null, null, since, null), cursor)
            found =
                page.items
                    .firstOrNull { entry ->
                        entry.action == SIMULATE_ACTION
                    }?.let { Instant.parse(it.occurredAt) }
            cursor = page.nextCursor
            pages++
        } while (found == null && cursor != null && pages < MAX_AUDIT_PAGES)
        return found
    }

    @Test
    fun managerReadsReceptionistIsRefusedAndTheReadIsAudited() {
        val config = config()
        runBlocking {
            val manager = SdkSessionFactory(config.server).open()
            var receptionist: SdkSession? = null
            var admin: SdkSession? = null
            try {
                assertEquals(SignIn.Active, manager.signIn(MANAGER, config.managerPassword))
                val core = manager.seed.core
                val managerId =
                    core.account
                        .me()
                        .userId

                val before = Instant.now().minusSeconds(120) // margem de relógio; o filtro por usuário já isola
                val simulation = core.guestPurge.simulation()
                assertEquals(PurgeModes.SIMULATE, simulation.configuredMode)
                assertTrue(simulation.retentionDays > 0, "prazo deve ser positivo")
                assertTrue(simulation.wouldPurge >= simulation.wouldPurgePastCap, "wouldPurge < wouldPurgePastCap")
                assertTrue(simulation.wouldPurgePastCap >= 0, "wouldPurgePastCap negativo")
                println(
                    "$TAG: gerente leu a simulação: modo ${simulation.configuredMode}, " +
                        "prazo ${simulation.retentionDays}d, " +
                        "teto ${simulation.fnrhHoldCapDays}d, a expurgar ${simulation.wouldPurge}, " +
                        "depois do teto ${simulation.wouldPurgePastCap}, no prazo ${simulation.notDue}",
                )

                receptionist = liveSession(config, "RECEPTIONIST")
                val refused =
                    runCatching {
                        receptionist.seed.core.guestPurge
                            .simulation()
                    }.exceptionOrNull()
                assertTrue(refused is ApiError.Problem && refused.status == 403, "recepção devia levar 403")
                println("$TAG: recepcionista recusada com 403 (${refused.code})")

                val managerEntry =
                    try {
                        findEntry(core, managerId, before)
                    } catch (e: ApiError.Problem) {
                        if (e.status != 403) throw e
                        println("$TAG: gerente sem audit.read; lendo a trilha como administrador")
                        admin = liveSession(config, "ADMIN")
                        findEntry(admin.seed.core, managerId, before)
                    }
                assertNotNull(managerEntry, "a consulta do gerente não apareceu na trilha")
                println("$TAG: entrada $SIMULATE_ACTION do gerente na trilha, às $managerEntry")
            } finally {
                admin?.shutDown()
                receptionist?.shutDown()
                manager.shutDown()
            }
        }
    }
}
