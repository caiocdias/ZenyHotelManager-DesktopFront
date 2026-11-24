package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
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
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val COMPANIES_READ = "guests.companies.read"
private val ACME = CompanyChoice("a0000000-0000-0000-0000-000000000001", "Acme Ltda")
private val SUL = CompanyChoice("a0000000-0000-0000-0000-000000000002", "Viagens Sul")

@OptIn(ExperimentalCoroutinesApi::class)
class GuestProfileStateTest {
    private fun FakeGuestSource.with(version: GuestVersion) = apply { profiles[version.guest.id.toString()] = version }

    private fun TestScope.profile(
        source: FakeGuestSource,
        id: Uuid,
        permissions: Set<String> = setOf(READ, MANAGE),
    ) = GuestProfileState(source, id.toString(), permissions, backgroundScope).also { runCurrent() }

    @Test
    fun loadsByIdAndKeepsTheVersion() =
        runTest {
            val read = GuestVersion(guest(fullName = "Maria"), "\"1\"")
            val source = FakeGuestSource().with(read)
            val state = profile(source, read.guest.id)

            assertEquals(listOf(read.guest.id.toString()), source.profileCalls)
            assertSame(read, state.version)
            assertFalse(state.loading)
            assertNull(state.error)
            assertTrue(state.canEdit)
            assertEquals(GuestTab.DATA, state.tab)
        }

    @Test
    fun mergedProfileIsReadOnlyAndPointsToSurvivor() =
        runTest {
            val survivor = GuestVersion(guest(fullName = "Maria Sobrevivente"), "\"7\"")
            val merged =
                GuestVersion(
                    guest(status = GuestResponse.Status.MERGED, mergedInto = survivor.guest.id),
                    "\"3\"",
                )
            val source = FakeGuestSource().with(merged).with(survivor)
            val state = profile(source, merged.guest.id)

            assertFalse(state.canEdit)
            assertEquals("Este perfil foi unificado a outro e não pode ser alterado.", state.statusNotice)
            assertEquals(survivor.guest.id.toString(), state.mergedInto)
            state.startEdit()
            assertNull(state.edit)

            state.openMergedInto()
            runCurrent()

            assertSame(survivor, state.version)
            assertEquals(survivor.guest.id.toString(), state.guestId)
            assertNull(state.mergedInto)
            assertTrue(state.canEdit)
        }

    @Test
    fun anonymizedProfileIsReadOnly() =
        runTest {
            val anonymized = GuestVersion(guest(status = GuestResponse.Status.ANONYMIZED), "\"2\"")
            val state = profile(FakeGuestSource().with(anonymized), anonymized.guest.id)

            assertFalse(state.canEdit)
            assertNull(state.mergedInto)
            assertEquals(
                "Os dados deste hóspede foram anonimizados; o perfil não pode ser alterado.",
                state.statusNotice,
            )
            state.startEdit()
            assertNull(state.edit)
        }

    @Test
    fun withoutManagePermissionThereIsNoEdit() =
        runTest {
            val read = GuestVersion(guest(), "\"1\"")
            val state = profile(FakeGuestSource().with(read), read.guest.id, permissions = setOf(READ))

            assertFalse(state.canEdit)
            state.startEdit()
            assertNull(state.edit)
        }

    @Test
    fun everyWriteReplacesTheStoredVersion() =
        runTest {
            val read = GuestVersion(guest(fullName = "Maria"), "\"1\"")
            val source = FakeGuestSource().with(read)
            val state = profile(source, read.guest.id)

            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()

            assertEquals("\"2\"", state.version?.etag)
            assertNull(state.edit, "a edição seguiu aberta depois de salvar")

            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()

            assertEquals("\"2\"", source.updateCalls[1].first.etag)
            assertEquals("\"3\"", state.version?.etag)

            val other = GuestVersion(read.guest.copy(fullName = "Maria Outra"), "\"9\"")
            state.replaceVersion(other)

            assertSame(other, state.version)
        }

    @Test
    fun preconditionRereadReplacesTheStoredVersion() =
        runTest {
            val read = GuestVersion(guest(fullName = "Maria"), "\"1\"")
            val source = FakeGuestSource().with(read)
            val state = profile(source, read.guest.id)
            val newer = GuestVersion(read.guest.copy(fullName = "Maria Nova"), "\"4\"")
            source.with(newer)
            source.updateFailures += ApiError.PreconditionFailed(null)

            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()

            assertSame(newer, state.version)
            assertNotNull(state.edit, "o 412 fechou a edição")
        }

    @Test
    fun loadFailureShowsTheMessageAndReloadRetries() =
        runTest {
            val read = GuestVersion(guest(), "\"1\"")
            val source = FakeGuestSource().with(read)
            source.profileFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = profile(source, read.guest.id)

            assertEquals("Você não tem permissão para esta ação.", state.error)
            assertNull(state.version)
            assertFalse(state.canEdit)

            source.profileFailure = null
            state.reload()
            runCurrent()

            assertSame(read, state.version)
            assertNull(state.error)
        }

    @Test
    fun selectsTheTab() =
        runTest {
            val read = GuestVersion(guest(), "\"1\"")
            val state = profile(FakeGuestSource().with(read), read.guest.id)

            state.selectTab(GuestTab.DOCUMENTS)

            assertEquals(GuestTab.DOCUMENTS, state.tab)
        }

    @Test
    fun dismissIsRefusedWhileAnEditIsOpen() =
        runTest {
            val read = GuestVersion(guest(), "\"1\"")
            val state = profile(FakeGuestSource().with(read), read.guest.id)
            assertTrue(state.canDismiss)

            state.startEdit()
            val name = assertNotNull(state.edit).form.fields.first { it.name == "fullName" }
            name.onChange("Maria Alterada")

            // Clicar fora ou o Esc não descartam a edição em silêncio: ela se fecha pelo "Cancelar".
            assertFalse(state.canDismiss)

            state.cancelEdit()

            assertTrue(state.canDismiss)
        }

    @Test
    fun editIsBlockedWhileADocumentIsBeingAddedAndOpensAfterwardsWithTheNewETag() =
        runTest {
            val read = GuestVersion(guest(), "\"1\"")
            val source = FakeGuestSource().with(read)
            val state = profile(source, read.guest.id)
            state.selectTab(GuestTab.DOCUMENTS)
            state.documents.draftType = "RG"
            state.documents.draftNumber = "123456789"
            val gate = CompletableDeferred<Unit>()
            source.writeGate = gate
            state.documents.add()
            runCurrent()
            assertTrue(state.documents.busy)

            assertFalse(state.canEdit)
            state.selectTab(GuestTab.DATA)
            state.startEdit()
            assertNull(state.edit, "abriu a edição com o acréscimo em voo")

            gate.complete(Unit)
            runCurrent()

            assertTrue(state.canEdit)
            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()

            assertEquals(listOf("\"2\""), source.updateCalls.map { it.first.etag })
        }

    @Test
    fun editIsBlockedWhileADocumentIsBeingRemovedAndOpensAfterwardsWithTheNewETag() =
        runTest {
            val withDocument = guest(documents = listOf(GuestDocumentResponse.Type.RG to "***89"))
            val read = GuestVersion(withDocument, "\"1\"")
            val source = FakeGuestSource().with(read)
            val state = profile(source, read.guest.id)
            state.selectTab(GuestTab.DOCUMENTS)
            val gate = CompletableDeferred<Unit>()
            source.writeGate = gate
            state.documents.remove(
                withDocument.documents
                    .single()
                    .id
                    .toString(),
            )
            state.documents.confirmRemoval()
            runCurrent()
            assertTrue(state.documents.busy)

            assertFalse(state.canEdit)
            state.selectTab(GuestTab.DATA)
            state.startEdit()
            assertNull(state.edit, "abriu a edição com a retirada em voo")

            gate.complete(Unit)
            runCurrent()

            assertTrue(state.canEdit)
            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()

            assertEquals(listOf("\"2\""), source.updateCalls.map { it.first.etag })
        }

    private fun linkedTo(
        choice: CompanyChoice,
        etag: String = "\"1\"",
    ) = GuestVersion(guest().copy(companyId = Option.Some(Uuid.parse(choice.id))), etag)

    private fun GuestVersion.linkedTo(choice: CompanyChoice) =
        GuestVersion(guest.copy(companyId = Option.Some(Uuid.parse(choice.id))), "\"2\"")

    @Test
    fun companyNameIsReadWithTheProfile() =
        runTest {
            val read = linkedTo(ACME)
            val source = FakeGuestSource().with(read)
            source.companies[ACME.id] = ACME.copy(active = false)
            val state = profile(source, read.guest.id, setOf(READ, MANAGE, COMPANIES_READ))

            assertEquals(listOf(ACME.id), source.companyCalls)
            assertEquals("Acme Ltda (desativada)", state.companyText)

            source.companies[SUL.id] = SUL
            state.replaceVersion(read.linkedTo(SUL))
            runCurrent()
            assertEquals(listOf(ACME.id, SUL.id), source.companyCalls)
            assertEquals("Viagens Sul", state.companyText)
        }

    @Test
    fun companyNameFallsBackWithoutPermissionOrOnFailure() =
        runTest {
            val read = linkedTo(ACME)
            val denied = FakeGuestSource().with(read)
            denied.companies[ACME.id] = ACME
            val withoutPermission = profile(denied, read.guest.id)
            assertEquals("Empresa vinculada", withoutPermission.companyText)
            assertTrue(denied.companyCalls.isEmpty())

            val failing = FakeGuestSource().with(read)
            val onFailure = profile(failing, read.guest.id, setOf(READ, MANAGE, COMPANIES_READ))
            assertEquals("Empresa vinculada", onFailure.companyText)
            assertNull(onFailure.error)

            val bare = GuestVersion(guest(), "\"1\"")
            val none = profile(FakeGuestSource().with(bare), bare.guest.id, setOf(READ, MANAGE, COMPANIES_READ))
            assertNull(none.companyText)
        }

    @Test
    fun olderCompanyReadIsDiscarded() =
        runTest {
            val read = linkedTo(ACME)
            val source = FakeGuestSource().with(read)
            source.companies[ACME.id] = ACME
            source.companies[SUL.id] = SUL
            val gate = CompletableDeferred<Unit>()
            source.companyGates += gate
            val state = profile(source, read.guest.id, setOf(READ, MANAGE, COMPANIES_READ))
            assertEquals("Empresa vinculada", state.companyText)

            state.replaceVersion(read.linkedTo(SUL))
            runCurrent()
            assertEquals("Viagens Sul", state.companyText)

            gate.complete(Unit)
            runCurrent()

            assertEquals("Viagens Sul", state.companyText)
        }
}
