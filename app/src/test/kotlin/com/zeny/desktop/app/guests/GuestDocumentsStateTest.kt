package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val REVEAL = "guests.documents.reveal"
private const val MASKED = "***.456.789-**"
private const val NUMBER = "52998224725"
private const val AUDIT = "Este acesso fica registrado na trilha de auditoria"

@OptIn(ExperimentalCoroutinesApi::class)
class GuestDocumentsStateTest {
    private val maria = guest(documents = listOf(GuestDocumentResponse.Type.CPF to MASKED))
    private val documentId =
        maria.documents
            .single()
            .id
            .toString()

    private fun source() =
        FakeGuestSource().apply {
            profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            numbers[documentId] = NUMBER
        }

    private fun TestScope.profile(
        source: FakeGuestSource,
        permissions: Set<String> = setOf(READ, MANAGE, REVEAL),
    ) = GuestProfileState(source, maria.id.toString(), permissions, backgroundScope).also {
        it.selectTab(GuestTab.DOCUMENTS)
        runCurrent()
    }

    private fun TestScope.revealed(
        source: FakeGuestSource = source(),
        permissions: Set<String> = setOf(READ, MANAGE, REVEAL),
    ): GuestProfileState {
        val profile = profile(source, permissions)
        profile.documents.reveal(documentId)
        runCurrent()
        assertEquals(NUMBER, profile.documents.revealed?.number)
        return profile
    }

    @Test
    fun revealShowsTheNumberWithTheAuditNotice() =
        runTest {
            val source = source()
            val profile = revealed(source)
            val documents = profile.documents

            assertEquals(listOf(maria.id.toString() to documentId), source.revealCalls)
            assertEquals(documentId, documents.revealed?.documentId)
            assertEquals(AUDIT, documents.auditNotice)
            assertFalse(NUMBER in documents.toString(), documents.toString())
            assertFalse(NUMBER in profile.toString(), profile.toString())
        }

    @Test
    fun withoutRevealPermissionNothingIsRevealed() =
        runTest {
            val source = source()
            val documents = profile(source, setOf(READ, MANAGE)).documents

            assertFalse(documents.canReveal)
            assertNull(documents.auditNotice)
            documents.reveal(documentId)
            runCurrent()

            assertTrue(source.revealCalls.isEmpty())
            assertNull(documents.revealed)
        }

    @Test
    fun switchingTabErasesTheNumber() =
        runTest {
            val profile = revealed()

            profile.selectTab(GuestTab.DATA)

            assertNull(profile.documents.revealed)
            profile.selectTab(GuestTab.DOCUMENTS)
            assertNull(profile.documents.revealed, "voltar à aba trouxe o número de volta")
        }

    @Test
    fun hidingErasesTheNumber() =
        runTest {
            val profile = revealed()

            profile.documents.hide()

            assertNull(profile.documents.revealed)
        }

    @Test
    fun closingTheProfileErasesTheNumber() =
        runTest {
            val profile = revealed()

            profile.close()

            assertNull(profile.documents.revealed)
            profile.documents.reveal(documentId)
            runCurrent()
            assertNull(profile.documents.revealed, "revelou depois de fechar")
        }

    @Test
    fun closingTheDocumentsStateErasesTheNumber() =
        runTest {
            val profile = revealed()

            profile.documents.close()

            assertNull(profile.documents.revealed)
        }

    @Test
    fun revealArrivingAfterHideIsDiscarded() =
        runTest {
            val source = source().apply { revealGate = CompletableDeferred() }
            val profile = profile(source)
            profile.documents.reveal(documentId)
            runCurrent()

            profile.selectTab(GuestTab.DATA)
            assertNotNull(source.revealGate).complete(Unit)
            runCurrent()

            assertNull(profile.documents.revealed, "a resposta atrasada mostrou o número fora da aba")
        }

    @Test
    fun addReloadsTheMaskedListAndTheNextEditSendsTheNewEtag() =
        runTest {
            val source = source()
            val profile = profile(source)
            val documents = profile.documents
            documents.draftType = "PASSPORT"
            documents.draftNumber = "AB123456"
            documents.draftCountry = "ar"

            documents.add()
            runCurrent()

            val (guestId, input) = source.addCalls.single()
            assertEquals(maria.id.toString(), guestId)
            assertEquals("PASSPORT", input.type)
            assertEquals("AB123456", input.number)
            assertEquals("AR", input.issuingCountry)
            assertEquals("\"2\"", profile.version?.etag)
            assertEquals(
                2,
                profile.version
                    ?.guest
                    ?.documents
                    ?.size,
            )
            assertEquals("", documents.draftNumber, "o número digitado ficou no estado depois de salvar")
            assertNull(documents.error)

            profile.selectTab(GuestTab.DATA)
            profile.startEdit()
            assertNotNull(profile.edit).save()
            runCurrent()

            assertEquals(
                "\"2\"",
                source.updateCalls
                    .single()
                    .first.etag,
            )
        }

    @Test
    fun brazilianDocumentGoesWithoutIssuingCountry() =
        runTest {
            val source = source()
            val documents = profile(source).documents
            documents.draftType = "RG"
            documents.draftNumber = "123456789"
            documents.draftCountry = "AR"

            documents.add()
            runCurrent()

            assertNull(
                source.addCalls
                    .single()
                    .second.issuingCountry,
            )
        }

    @Test
    fun removeReloadsTheListAndErasesItsRevealedNumber() =
        runTest {
            val source = source()
            val profile = revealed(source)

            profile.documents.remove(documentId)
            profile.documents.confirmRemoval()
            runCurrent()

            assertEquals(listOf(maria.id.toString() to documentId), source.removeCalls)
            assertNull(profile.documents.revealed)
            assertEquals("\"2\"", profile.version?.etag)
            assertTrue(
                profile.version
                    ?.guest
                    ?.documents
                    .orEmpty()
                    .isEmpty(),
            )
        }

    @Test
    fun addValidatesBeforeTheServer() =
        runTest {
            val source = source()
            val documents = profile(source).documents
            documents.draftType = "PASSPORT"

            documents.add()
            assertEquals("Informe o número do documento.", documents.numberError)
            assertEquals("Informe o país emissor.", documents.countryError)

            documents.draftNumber = "AB123456"
            documents.draftCountry = "ARG"
            documents.add()
            assertNull(documents.numberError)
            assertEquals("Use 2 letras, como AR.", documents.countryError)

            runCurrent()
            assertTrue(source.addCalls.isEmpty())
        }

    @Test
    fun catalogErrorsInPortuguese() =
        runTest {
            val cases =
                listOf(
                    ApiError.Problem(409, "DOCUMENT_ALREADY_RECORDED", "duplicate", emptyList()) to
                        "Este documento já está cadastrado.",
                    ApiError.Problem(404, "GUEST_DOCUMENT_NOT_FOUND", "not found", emptyList()) to
                        "O documento do hóspede não foi encontrado.",
                    ApiError.Problem(403, "PERMISSION_DENIED", "Forbidden", emptyList()) to
                        "Você não tem permissão para esta ação.",
                )
            for ((failure, message) in cases) {
                val source = source()
                val profile = profile(source)
                val documents = profile.documents

                source.documentFailure = failure
                documents.draftNumber = NUMBER
                documents.add()
                runCurrent()
                assertEquals(message, documents.error)
                assertEquals(NUMBER, documents.draftNumber, "a recusa apagou o que foi digitado")
                assertEquals("\"1\"", profile.version?.etag)

                source.documentFailure = failure
                documents.remove(documentId)
                documents.confirmRemoval()
                runCurrent()
                assertEquals(message, documents.error)

                source.revealFailure = failure
                documents.reveal(documentId)
                runCurrent()
                assertEquals(message, documents.error)
                assertNull(documents.revealed)
                profile.close()
            }
        }

    @Test
    fun withoutManageThereIsNoAddNorRemove() =
        runTest {
            val source = source()
            val documents = profile(source, setOf(READ, REVEAL)).documents
            documents.draftNumber = NUMBER

            assertFalse(documents.canManage)
            documents.add()
            documents.remove(documentId)
            documents.confirmRemoval()
            runCurrent()

            assertNull(documents.pendingRemoval)
            assertTrue(source.addCalls.isEmpty())
            assertTrue(source.removeCalls.isEmpty())
            assertTrue(documents.canReveal)
        }

    @Test
    fun mergedProfileOffersNoDocumentAction() =
        runTest {
            val merged = maria.copy(status = GuestResponse.Status.MERGED)
            val source = source().apply { profiles[maria.id.toString()] = GuestVersion(merged, "\"1\"") }
            val documents = profile(source).documents

            assertFalse(documents.canManage)
            assertFalse(documents.canReveal)
            documents.reveal(documentId)
            runCurrent()
            assertTrue(source.revealCalls.isEmpty())
        }

    @Test
    fun anOpenWriteKeepsTheProfileFromBeingDismissed() =
        runTest {
            val profile = profile(source())

            profile.documents.draftNumber = "123456789"
            profile.documents.draftType = "RG"
            profile.documents.add()

            assertFalse(profile.canDismiss, "fechar no meio da escrita deixaria o resultado desconhecido")
            runCurrent()
            assertTrue(profile.canDismiss)
        }

    @Test
    fun removeOnlyAfterConfirmation() =
        runTest {
            val source = source()
            val documents = profile(source).documents

            documents.remove(documentId)
            runCurrent()

            assertEquals(documentId, documents.pendingRemoval?.id?.toString())
            assertTrue(source.removeCalls.isEmpty(), "retirou sem confirmar")

            documents.cancelRemoval()
            documents.confirmRemoval()
            runCurrent()

            assertNull(documents.pendingRemoval)
            assertTrue(source.removeCalls.isEmpty(), "cancelar retirou o documento")

            documents.remove(documentId)
            documents.confirmRemoval()
            runCurrent()

            assertNull(documents.pendingRemoval)
            assertEquals(listOf(maria.id.toString() to documentId), source.removeCalls)
        }

    @Test
    fun closingDropsThePendingRemoval() =
        runTest {
            val source = source()
            val profile = profile(source)
            profile.documents.remove(documentId)

            profile.close()
            profile.documents.confirmRemoval()
            runCurrent()

            assertNull(profile.documents.pendingRemoval)
            assertTrue(source.removeCalls.isEmpty())
        }

    @Test
    fun documentActionsWaitForTheOpenEdit() =
        runTest {
            val source = source()
            val profile = profile(source)
            val documents = profile.documents
            assertTrue(documents.canManage)
            assertNull(documents.manageHint)
            profile.startEdit()
            assertNotNull(profile.edit)

            assertFalse(documents.canManage)
            assertEquals("Conclua ou cancele a edição dos Dados.", documents.manageHint)
            documents.draftNumber = "123456789"
            documents.draftType = "RG"
            documents.add()
            documents.remove(documentId)
            documents.confirmRemoval()
            runCurrent()
            assertTrue(source.addCalls.isEmpty(), "acrescentou com a edição aberta")
            assertTrue(source.removeCalls.isEmpty(), "retirou com a edição aberta")

            // Revelar não muda a versão: segue disponível.
            assertTrue(documents.canReveal)

            profile.cancelEdit()

            assertTrue(documents.canManage)
            assertNull(documents.manageHint)
        }

    @Test
    fun documentActionsWaitForAnotherProfileWrite() =
        runTest {
            val source = source()
            val profile = profile(source)
            val documents = profile.documents
            val gate = CompletableDeferred<Unit>()
            source.consentGate = gate
            profile.consents.grantPurpose = "MARKETING"
            profile.consents.grantSource = "PHONE"
            profile.consents.grant()
            runCurrent()
            assertTrue(profile.writeBusy)

            assertFalse(documents.canManage, "acrescentar e retirar seguem oferecidos com outra escrita em voo")
            assertEquals("Aguarde a outra gravação do perfil terminar.", documents.manageHint)

            gate.complete(Unit)
            runCurrent()

            assertTrue(documents.canManage)
            assertNull(documents.manageHint)
        }

    @Test
    fun ownDocumentWriteKeepsTheActionsWithoutTheHint() =
        runTest {
            val source = source().apply { writeGate = CompletableDeferred() }
            val documents = profile(source).documents
            documents.draftNumber = NUMBER

            documents.add()
            runCurrent()
            assertTrue(documents.busy)

            assertTrue(documents.canManage)
            assertNull(documents.manageHint)
            assertNotNull(source.writeGate).complete(Unit)
            runCurrent()
        }
}
