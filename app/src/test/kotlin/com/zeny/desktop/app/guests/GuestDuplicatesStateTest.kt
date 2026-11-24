package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse.ReasonsItem as Reason

private const val READ = "guests.profiles.read"
private const val MERGE = "guests.profiles.merge"
private const val EMPTY_FIELDS = "Os campos vazios do perfil que fica recebem os do absorvido, mesmo sem marcar."
private const val IRREVERSIBLE = "O perfil absorvido fica como unificado e não volta."

/** O diálogo "Duplicados": a lista de pares pelo cursor, a comparação lado a lado e a mesclagem com confirmação. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por regra: lista, comparação, restrição, mesclagem e falhas
class GuestDuplicatesStateTest {
    private val ana =
        guest(
            fullName = "Ana Souza",
            gender = GuestResponse.Gender.OTHER,
            genderDescription = "Não binária",
            vip = true,
            address = SAMPLE_ADDRESS,
            documents = listOf(GuestDocumentResponse.Type.CPF to "***.456.789-**"),
        ).copy(
            socialName = Option.Some("Ana S."),
            birthDate = Option.Some("1990-05-17"),
            nationality = Option.Some("BR"),
            email = Option.Some("ana@exemplo.test"),
            phone = Option.Some("+55 48 99999-0000"),
            notes = Option.Some("Chega tarde"),
            preferences = GuestPreferencesDto(floor = Option.Some("Alto"), bed = Option.Some("Casal")),
        )

    private val anaDuplicate =
        guest(
            fullName = "Ana P. Souza",
            residenceCountry = "AR",
            documents = listOf(GuestDocumentResponse.Type.PASSPORT to "*****1234"),
        ).copy(email = Option.Some("ana@exemplo.test"))

    private val bruno = guest(fullName = "Bruno Lima")
    private val brunoDuplicate = guest(fullName = "Bruno A. Lima")

    private val anaPair = candidate(ana, anaDuplicate, listOf(Reason.DOCUMENT, Reason.EMAIL))
    private val brunoPair = candidate(bruno, brunoDuplicate, listOf(Reason.EMAIL))

    private fun source(): FakeGuestSource =
        FakeGuestSource().apply {
            candidatePages[null] = Page(listOf(anaPair), "c-2")
            candidatePages["c-2"] = Page(listOf(brunoPair), null)
            val versions = listOf(ana to "\"4\"", anaDuplicate to "\"7\"", bruno to "\"1\"", brunoDuplicate to "\"2\"")
            for ((profile, etag) in versions) profiles[profile.id.toString()] = GuestVersion(profile, etag)
        }

    private fun TestScope.state(
        source: FakeGuestSource = source(),
        permissions: Set<String> = setOf(READ, MERGE),
    ) = GuestDuplicatesState(source, permissions, backgroundScope).also { runCurrent() }

    private fun TestScope.compared(
        source: FakeGuestSource,
        permissions: Set<String> = setOf(READ, MERGE),
    ): GuestDuplicatesState {
        val state = state(source, permissions)
        state.compare(state.pairs.first())
        runCurrent()
        return state
    }

    private fun TestScope.mergeConfirmed(state: GuestDuplicatesState) {
        state.requestMerge()
        state.confirmMerge()
        runCurrent()
    }

    @Test
    fun theEntryOnlyExistsWithProfilesRead() =
        runTest {
            assertTrue(GuestDuplicatesState.offered(setOf(READ)))
            assertFalse(GuestDuplicatesState.offered(setOf(MERGE)))
            assertFalse(GuestDuplicatesState.offered(emptySet()))

            val source = source()
            state(source, permissions = setOf(MERGE))

            assertTrue(source.candidateCalls.isEmpty(), "sem guests.profiles.read nada vai ao servidor")
        }

    @Test
    fun theListShowsTheReasonsByTheFixedLabelsAndTheMaskedDocuments() =
        runTest {
            val state = state()

            val pair = state.pairs.single()
            assertEquals(ana.id.toString(), pair.firstId)
            assertEquals(anaDuplicate.id.toString(), pair.secondId)
            assertEquals("Ana Souza", pair.firstName)
            assertEquals("Ana P. Souza", pair.secondName)
            assertEquals("Documento igual · Mesmo e-mail", pair.reasons)
            assertEquals("CPF ***.456.789-**", pair.firstDocuments)
            assertEquals("Passaporte *****1234", pair.secondDocuments)
            assertEquals("Mesmo e-mail", GuestText.reason(Reason.EMAIL))
            assertEquals("Documento igual", GuestText.reason(Reason.DOCUMENT))
            assertTrue(state.hasMore)
            assertFalse("Ana" in pair.toString())
        }

    @Test
    fun theListLoadsMoreByTheCursor() =
        runTest {
            val source = source()
            val state = state(source)

            state.loadMore()
            runCurrent()

            assertEquals(listOf(null, "c-2"), source.candidateCalls)
            assertEquals(listOf("Ana Souza", "Bruno Lima"), state.pairs.map { it.firstName })
            assertFalse(state.hasMore)
        }

    @Test
    fun compareReadsBothProfilesAndShowsThemSideBySide() =
        runTest {
            val source = source()
            val state = compared(source)

            assertEquals(listOf(ana.id.toString(), anaDuplicate.id.toString()), source.profileCalls)
            val comparison = assertNotNull(state.comparison)
            assertEquals("\"4\"", comparison.first.etag)
            assertEquals("\"7\"", comparison.second.etag)
            assertTrue(comparison.survivorIsFirst, "o primeiro do par vem marcado como sobrevivente")
            val rows = comparison.rows.associate { it.label to (it.first to it.second) }
            assertEquals(
                listOf(
                    "Nome completo",
                    "Nome social",
                    "Nascimento",
                    "Nacionalidade",
                    "Gênero",
                    "E-mail",
                    "Telefone",
                    "País de residência",
                    "Endereço",
                    "Preferências",
                    "Observações",
                    "Documentos",
                    "VIP",
                ),
                comparison.rows.map { it.label },
            )
            assertEquals("Ana Souza" to "Ana P. Souza", rows["Nome completo"])
            assertEquals("Ana S." to "—", rows["Nome social"])
            assertEquals("17/05/1990" to "—", rows["Nascimento"])
            assertEquals("BR" to "—", rows["Nacionalidade"])
            assertEquals("Outro (Não binária)" to "—", rows["Gênero"])
            assertEquals("ana@exemplo.test" to "ana@exemplo.test", rows["E-mail"])
            assertEquals("+55 48 99999-0000" to "—", rows["Telefone"])
            assertEquals("BR" to "AR", rows["País de residência"])
            assertEquals(
                "Rua das Flores, 100, Centro, Florianópolis/SC, CEP 88010000" to "—",
                rows["Endereço"],
            )
            assertEquals("Andar: Alto · Cama: Casal" to "—", rows["Preferências"])
            assertEquals("Chega tarde" to "—", rows["Observações"])
            assertEquals("CPF ***.456.789-**" to "Passaporte *****1234", rows["Documentos"])
            assertEquals("Sim" to "Não", rows["VIP"])
        }

    @Test
    fun theComparisonShowsTheProfilesReadNotTheOnesFromTheList() =
        runTest {
            val source = source()
            val newer = ana.copy(fullName = "Ana Souza Nova")
            source.profiles[ana.id.toString()] = GuestVersion(newer, "\"5\"")

            val state = compared(source)

            assertEquals("Ana Souza Nova", assertNotNull(state.comparison).rows.first().first)
        }

    @Test
    fun takeFromMergedBoxesAreTheFixedOnesWithTheirLabels() =
        runTest {
            assertEquals(
                listOf(
                    "FULL_NAME" to "Nome completo",
                    "SOCIAL_NAME" to "Nome social",
                    "NATIONALITY" to "Nacionalidade",
                    "BIRTH_DATE" to "Nascimento",
                    "GENDER" to "Gênero (com a descrição)",
                    "EMAIL" to "E-mail",
                    "PHONE" to "Telefone",
                    "RESIDENCE" to "País de residência e endereço",
                    "PREFERENCES" to "Preferências",
                    "NOTES" to "Observações",
                ),
                GuestText.TAKE_FROM_MERGED,
            )
            val offered = GuestText.TAKE_FROM_MERGED.map { it.first }
            for (excluded in listOf("COMPANY", "SENSITIVE_DATA", "DIETARY_RESTRICTIONS")) {
                assertFalse(excluded in offered, excluded)
            }

            val source = source()
            val state = compared(source)
            state.toggleTake("EMAIL")
            state.toggleTake("PHONE")
            state.toggleTake("NOTES")
            state.toggleTake("NOTES")
            state.toggleTake("COMPANY")
            mergeConfirmed(state)

            assertEquals(setOf("EMAIL", "PHONE"), source.mergeCalls.single().takeFromMerged)
        }

    @Test
    fun withoutAnyChoiceTakeFromMergedIsEmpty() =
        runTest {
            val source = source()
            val state = compared(source)

            mergeConfirmed(state)

            assertEquals(emptySet<String>(), source.mergeCalls.single().takeFromMerged)
        }

    @Test
    fun swapSurvivorChangesTheMergePath() =
        runTest {
            val source = source()
            val state = compared(source)
            state.toggleTake("EMAIL")

            state.swapSurvivor()
            val comparison = assertNotNull(state.comparison)
            assertFalse(comparison.survivorIsFirst)
            assertSame(comparison.second, comparison.survivor)
            assertSame(comparison.first, comparison.absorbed)
            assertEquals(emptySet<String>(), state.takeFromMerged, "as escolhas eram do outro absorvido")
            mergeConfirmed(state)

            val call = source.mergeCalls.single()
            assertEquals(anaDuplicate.id, call.survivor.guest.id, "o caminho passa ao outro perfil")
            assertEquals("\"7\"", call.survivor.etag, "o If-Match passa ao outro perfil")
            assertEquals(ana.id.toString(), call.mergedGuestId)
        }

    @Test
    fun confirmationNamesSurvivorAndAbsorbed() =
        runTest {
            val source = source()
            val state = compared(source)

            state.requestMerge()
            val first = assertNotNull(state.confirmation)
            assertTrue(source.mergeCalls.isEmpty(), "pedir não mescla: só a confirmação mescla")
            assertEquals(
                "Fica o perfil de Ana Souza, à esquerda (CPF ***.456.789-**); " +
                    "o de Ana P. Souza, à direita (Passaporte *****1234), será absorvido. $EMPTY_FIELDS $IRREVERSIBLE",
                first,
            )

            state.cancelMerge()
            assertNull(state.confirmation)
            state.swapSurvivor()
            state.requestMerge()

            assertEquals(
                "Fica o perfil de Ana P. Souza, à direita (Passaporte *****1234); " +
                    "o de Ana Souza, à esquerda (CPF ***.456.789-**), será absorvido. $EMPTY_FIELDS $IRREVERSIBLE",
                state.confirmation,
            )
            runCurrent()
            assertTrue(source.mergeCalls.isEmpty())
        }

    @Test
    fun confirmationDistinguishesProfilesWithTheSameName() =
        runTest {
            val twin = guest(fullName = "Ana Souza")
            val source =
                source().apply {
                    candidatePages[null] = Page(listOf(candidate(ana, twin)), null)
                    profiles[twin.id.toString()] = GuestVersion(twin, "\"9\"")
                }
            val state = compared(source)

            state.requestMerge()
            assertEquals(
                "Fica o perfil de Ana Souza, à esquerda (CPF ***.456.789-**); " +
                    "o de Ana Souza, à direita (sem documento), será absorvido. $EMPTY_FIELDS $IRREVERSIBLE",
                state.confirmation,
            )
            state.cancelMerge()
            state.swapSurvivor()
            state.requestMerge()

            assertEquals(
                "Fica o perfil de Ana Souza, à direita (sem documento); " +
                    "o de Ana Souza, à esquerda (CPF ***.456.789-**), será absorvido. $EMPTY_FIELDS $IRREVERSIBLE",
                state.confirmation,
            )
        }

    @Test
    fun withoutMergePermissionTheMergeIsNotOffered() =
        runTest {
            val source = source()
            val state = compared(source, permissions = setOf(READ))

            assertFalse(state.mergeOffered)
            assertFalse(state.canMerge)
            state.requestMerge()
            state.confirmMerge()
            runCurrent()

            assertNull(state.confirmation)
            assertTrue(source.mergeCalls.isEmpty())
        }

    @Test
    fun localRejectionBeforeTheNetworkIsDefinitive() =
        runTest {
            val fake = source()
            val rejecting =
                object : GuestSource by fake {
                    override suspend fun mergeGuests(
                        survivor: GuestVersion,
                        mergedGuestId: String,
                        takeFromMerged: Set<String>,
                    ) = throw LocalValidationException("o sobrevivente não tem ETag")
                }
            val state = GuestDuplicatesState(rejecting, setOf(READ, MERGE), backgroundScope).also { runCurrent() }
            state.compare(state.pairs.first())
            runCurrent()

            mergeConfirmed(state)

            assertEquals("A mesclagem não foi enviada.", state.message)
            assertNotNull(state.comparison, "a comparação continua aberta")
            assertEquals(listOf<String?>(null), fake.candidateCalls, "a lista não é relida")
            assertFalse(state.searchIsStale, "nada foi ao servidor")
            assertFalse(state.merging)
        }

    @Test
    fun forbiddenMergeShowsTheCatalogMessage() =
        runTest {
            val source = source()
            source.mergeFailures += ApiError.Problem(403, "ACCESS_DENIED", "Forbidden", emptyList())
            val state = compared(source)

            mergeConfirmed(state)

            assertEquals("Você não tem permissão para esta ação.", state.message)
            assertNotNull(state.comparison, "a comparação continua aberta")
            assertNull(state.notice)
        }

    @Test
    fun editBetweenCompareAndMergeGivesPreconditionFailed() =
        runTest {
            val source = source()
            val state = compared(source)
            val edited = ana.copy(fullName = "Ana Souza Editada")
            source.profiles[ana.id.toString()] = GuestVersion(edited, "\"5\"")
            source.mergeFailures += ApiError.PreconditionFailed(null)
            state.toggleTake("EMAIL")

            mergeConfirmed(state)

            assertEquals(
                "\"4\"",
                source.mergeCalls
                    .single()
                    .survivor.etag,
                "foi com o ETag lido em Comparar",
            )
            assertEquals(1, source.mergeCalls.size, "não reenvia sozinho")
            assertEquals(
                listOf(ana.id.toString(), anaDuplicate.id.toString(), ana.id.toString(), anaDuplicate.id.toString()),
                source.profileCalls,
                "relê os dois perfis",
            )
            val comparison = assertNotNull(state.comparison)
            assertEquals("\"5\"", comparison.survivor.etag)
            assertEquals("Ana Souza Editada", comparison.rows.first().first)
            assertTrue(comparison.survivorIsFirst)
            assertEquals(
                "Alguém alterou este registro; os dois perfis foram relidos. Revise e mescle de novo.",
                state.message,
            )

            mergeConfirmed(state)

            assertEquals("\"5\"", source.mergeCalls[1].survivor.etag)
        }

    @Test
    fun preconditionFailedWithoutRereadClosesTheComparison() =
        runTest {
            val source = source()
            val state = compared(source)
            source.mergeFailures += ApiError.PreconditionFailed(null)
            source.profileFailure = ApiError.Network(IOException("caiu"))

            mergeConfirmed(state)

            assertNull(state.comparison)
            assertEquals(
                "Alguém alterou este registro, e não foi possível reler os perfis. Compare de novo.",
                state.message,
            )
            assertEquals(1, source.mergeCalls.size)
        }

    @Test
    fun documentConflictShowsTheCatalogMessage() =
        runTest {
            val source = source()
            source.mergeFailures += ApiError.Problem(409, "GUEST_MERGE_DOCUMENT_CONFLICT", "conflito", emptyList())
            val state = compared(source)

            mergeConfirmed(state)

            assertEquals(
                "Os perfis têm documentos do mesmo tipo com números diferentes. " +
                    "Retire o documento errado de um deles antes de unificar.",
                state.message,
            )
            assertNotNull(state.comparison)
            assertEquals(listOf("Ana Souza"), state.pairs.map { it.firstName }, "o par continua na lista")
            assertEquals(listOf<String?>(null), source.candidateCalls, "a lista não foi relida")
        }

    @Test
    fun networkFailureOrAlreadyMergedRereadsTheCandidates() =
        runTest {
            val failures =
                listOf(
                    ApiError.Network(IOException("caiu")) to "Não foi possível falar com o servidor.",
                    ApiError.Problem(409, "GUEST_ALREADY_MERGED", null, emptyList()) to
                        "Este perfil de hóspede já foi unificado a outro.",
                )
            for ((failure, text) in failures) {
                val source = source()
                source.mergeFailures += failure
                val state = compared(source)

                mergeConfirmed(state)

                assertEquals(listOf<String?>(null, null), source.candidateCalls, "relê a lista de candidatos")
                assertNull(state.comparison)
                assertTrue(state.message.orEmpty().startsWith(text), state.message)
                assertTrue(state.message.orEmpty().endsWith("A lista de duplicados foi relida."), state.message)
                assertTrue(state.searchIsStale, "o resultado pode ter mudado a busca")
                assertEquals(1, source.mergeCalls.size)
            }
        }

    @Test
    fun unknownOutcomeFollowsTheCoreWriteFailureClassification() =
        runTest {
            val unknown =
                listOf(
                    ApiError.Problem(500, "INTERNAL_ERROR", null, emptyList()),
                    ApiError.Problem(503, null, null, emptyList()),
                    ApiError.SessionEnded(null),
                    ApiError.Unexpected(502),
                    ApiError.IncompatibleResponse(IllegalStateException("ilegível")),
                )
            for (failure in unknown) {
                val source = source()
                source.mergeFailures += failure
                val state = compared(source)

                mergeConfirmed(state)

                assertEquals(listOf<String?>(null, null), source.candidateCalls, failure::class.simpleName)
                assertNull(state.comparison, failure::class.simpleName)
                assertTrue(state.searchIsStale, failure::class.simpleName)
            }
            val definitive =
                listOf(
                    ApiError.Unexpected(418),
                    ApiError.Problem(404, "GUEST_NOT_FOUND", null, emptyList()),
                    ApiError.Problem(409, "GUEST_MERGE_SAME_PROFILE", null, emptyList()),
                )
            for (failure in definitive) {
                val source = source()
                source.mergeFailures += failure
                val state = compared(source)

                mergeConfirmed(state)

                assertEquals(listOf<String?>(null), source.candidateCalls, failure::class.simpleName)
                assertNotNull(state.comparison, failure::class.simpleName)
                assertEquals(failure.userMessage, state.message)
                assertFalse(state.searchIsStale, failure::class.simpleName)
            }
        }

    @Test
    fun theOldPairsDisappearWhileTheListIsReread() =
        runTest {
            for (failure in listOf(null, ApiError.Network(IOException("caiu")))) {
                val source = source()
                failure?.let { source.mergeFailures += it }
                val state = compared(source)
                val old = state.pairs.single()
                val gate = CompletableDeferred<Unit>()
                source.candidatesGate = gate

                mergeConfirmed(state)

                assertTrue(state.pairs.isEmpty(), "o par antigo não fica clicável durante a releitura")
                assertFalse(state.hasMore)
                assertFalse(state.noPairs, "ainda não se sabe se há pares")
                state.compare(old)
                runCurrent()
                assertNull(state.comparison)

                gate.complete(Unit)
                runCurrent()
                assertFalse(state.loading)
            }
        }

    @Test
    fun fullResultConcludesWithTheNotice() =
        runTest {
            val source = source()
            val state = compared(source)
            assertFalse(state.searchIsStale)

            mergeConfirmed(state)

            assertEquals("Perfis unificados.", state.notice)
            assertNull(state.message)
            assertNull(state.comparison)
            assertNull(state.confirmation)
            assertTrue(state.searchIsStale)
        }

    @Test
    fun summaryResultConcludesWithoutProfileFields() =
        runTest {
            val source = source().apply { mergeAnswersSummary = true }
            val state = compared(source)
            val readsBefore = source.profileCalls.size

            mergeConfirmed(state)

            assertEquals("Perfis unificados.", state.notice)
            assertNull(state.message)
            assertNull(state.comparison)
            assertEquals(readsBefore, source.profileCalls.size, "nenhum perfil é lido depois do resumo")
            assertTrue(state.searchIsStale)
        }

    @Test
    fun pairDisappearsAfterMergeAndListPagesByCursor() =
        runTest {
            val source = source()
            val state = compared(source)

            mergeConfirmed(state)

            assertEquals(listOf<String?>(null, null), source.candidateCalls, "a lista é relida do começo")
            assertTrue(state.pairs.isEmpty(), "o par mesclado sumiu")
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()

            assertEquals(listOf(null, null, "c-2"), source.candidateCalls)
            assertEquals(listOf("Bruno Lima"), state.pairs.map { it.firstName })
        }

    @Test
    fun mergeInFlightBlocksClosingAndAnotherWrite() =
        runTest {
            val source = source()
            val gate = CompletableDeferred<Unit>()
            source.mergeGate = gate
            val state = compared(source)
            assertTrue(state.canDismiss)

            state.requestMerge()
            state.confirmMerge()
            runCurrent()

            assertTrue(state.merging)
            assertFalse(state.canDismiss)
            assertFalse(state.canMerge)
            state.confirmMerge()
            state.requestMerge()
            state.swapSurvivor()
            state.toggleTake("EMAIL")
            state.compare(state.pairs.first())
            runCurrent()
            assertEquals(1, source.mergeCalls.size, "nenhuma outra escrita")
            assertTrue(assertNotNull(state.comparison).survivorIsFirst)
            assertEquals(emptySet<String>(), state.takeFromMerged)
            assertEquals(2, source.profileCalls.size)

            gate.complete(Unit)
            runCurrent()

            assertFalse(state.merging)
            assertTrue(state.canDismiss)
            assertEquals("Perfis unificados.", state.notice)
        }

    @Test
    fun aFailedCandidateReadShowsTheCatalogMessage() =
        runTest {
            val source = source()
            source.candidatesFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())

            val state = state(source)

            assertEquals("Você não tem permissão para esta ação.", state.error)
            assertTrue(state.pairs.isEmpty())
        }

    private fun restrictedGuest(
        base: GuestResponse,
        reason: String,
    ) = base.copy(restriction = Option.Some(GuestRestrictionResponse(reason, Option.Undefined, "2026-11-20T13:00:00Z")))

    private fun TestScope.comparedPair(
        first: GuestResponse,
        second: GuestResponse,
    ): GuestDuplicatesState {
        val source =
            FakeGuestSource().apply {
                candidatePages[null] = Page(listOf(candidate(first, second)), null)
                profiles[first.id.toString()] = GuestVersion(first, "\"1\"")
                profiles[second.id.toString()] = GuestVersion(second, "\"2\"")
            }
        return compared(source)
    }

    @Test
    fun comparisonShowsTheRestrictionOfEachProfile() =
        runTest {
            val restrictedSecond = restrictedGuest(anaDuplicate, "Conduta inadequada")
            val state = comparedPair(ana, restrictedSecond)

            val comparison = assertNotNull(state.comparison)
            val row = comparison.rows.single { it.label == "Lista de restrição" }
            assertEquals("—", row.first)
            assertEquals("Hóspede na lista de restrição: Conduta inadequada", row.second)
            assertEquals("A restrição do perfil absorvido passa ao perfil que fica.", comparison.restrictionNote)

            state.swapSurvivor()

            assertNull(assertNotNull(state.comparison).restrictionNote, "o restrito é o que fica: nada passa")
        }

    @Test
    fun comparisonWithBothRestrictedShowsEachReasonWithoutThePropagationNote() =
        runTest {
            val state =
                comparedPair(restrictedGuest(ana, "Primeiro motivo"), restrictedGuest(anaDuplicate, "Segundo motivo"))

            val comparison = assertNotNull(state.comparison)
            val row = comparison.rows.single { it.label == "Lista de restrição" }
            assertEquals("Hóspede na lista de restrição: Primeiro motivo", row.first)
            assertEquals("Hóspede na lista de restrição: Segundo motivo", row.second)
            assertNull(comparison.restrictionNote)
        }

    @Test
    fun comparisonWithoutRestrictionHasNeitherRowNorNote() =
        runTest {
            val comparison = assertNotNull(comparedPair(ana, anaDuplicate).comparison)

            assertTrue(comparison.rows.none { it.label == "Lista de restrição" })
            assertNull(comparison.restrictionNote)
        }

    @Test
    fun otherIllegalArgumentIsNotTreatedAsLocalRefusal() =
        runTest {
            val fake = source()
            val failing =
                object : GuestSource by fake {
                    override suspend fun mergeGuests(
                        survivor: GuestVersion,
                        mergedGuestId: String,
                        takeFromMerged: Set<String>,
                    ) = throw IllegalArgumentException("outro argumento")
                }
            val state = GuestDuplicatesState(failing, setOf(READ, MERGE), backgroundScope).also { runCurrent() }
            state.compare(state.pairs.first())
            runCurrent()

            mergeConfirmed(state)

            assertTrue(state.searchIsStale, "resultado desconhecido: o caminho genérico relê a lista")
            assertTrue(assertNotNull(state.message).endsWith("A lista de duplicados foi relida."))
            assertFalse(state.merging)
        }

    @Test
    fun staleComparisonTextIsNotShownWhileTheComparisonIsOpen() =
        runTest {
            val fake = source()
            val rejecting =
                object : GuestSource by fake {
                    override suspend fun mergeGuests(
                        survivor: GuestVersion,
                        mergedGuestId: String,
                        takeFromMerged: Set<String>,
                    ) = throw LocalValidationException("recusa")
                }
            val state = GuestDuplicatesState(rejecting, setOf(READ, MERGE), backgroundScope).also { runCurrent() }
            state.compare(state.pairs.first())
            runCurrent()

            mergeConfirmed(state)

            assertNotNull(state.comparison, "a comparação continua aberta")
            assertFalse("Compare" in assertNotNull(state.message), "a comparação aberta não manda comparar de novo")

            val closing = source()
            val closed = compared(closing)
            closing.mergeFailures += ApiError.PreconditionFailed(null)
            closing.profileFailure = ApiError.Network(IOException("caiu"))
            mergeConfirmed(closed)

            assertNull(closed.comparison)
            assertTrue("Compare de novo" in assertNotNull(closed.message), "fechada pela falha: manda comparar")
        }

    @Test
    fun listRereadFailureOffersRetry() =
        runTest {
            val source = source()
            val state = compared(source)
            source.candidatesFailure = ApiError.Network(IOException("caiu"))

            mergeConfirmed(state)

            assertNotNull(state.error, "a releitura da lista falhou")
            assertTrue(state.canRetryList)

            state.reload()
            runCurrent()

            assertNull(state.error)
            assertFalse(state.canRetryList)
            assertTrue(state.loaded, "a lista foi relida")
            assertEquals(3, source.candidateCalls.size, "a leitura inicial, a que falhou e a do botão")
        }

    @Test
    fun toStringShowsNoGuestData() =
        runTest {
            val state = compared(source())
            state.requestMerge()

            for (text in listOf(state.toString(), assertNotNull(state.comparison).toString())) {
                assertFalse("Ana" in text, text)
                assertFalse(ana.id.toString() in text, text)
            }
        }
}
