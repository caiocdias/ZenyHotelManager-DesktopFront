package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.cli.Secret
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoadArgsTest {
    @TempDir
    lateinit var dir: Path

    private val adminPassword = "FAKE-ADMIN-SENHA-1"
    private val env = mapOf("ZENY_LOAD_ADMIN_PASSWORD" to adminPassword)
    private val connection = listOf("--server", "https://hotel.exemplo.com", "--admin-login", "admin")

    private fun ok(
        args: List<String>,
        env: Map<String, String> = this.env,
    ): LoadConfig = assertIs<LoadParse.Ok>(LoadArgs.parse(args, env)).config

    private fun invalid(
        args: List<String>,
        env: Map<String, String> = this.env,
    ): String = assertIs<LoadParse.Invalid>(LoadArgs.parse(args, env)).message

    // --- parse ------------------------------------------------------------------------------------------------

    @Test
    fun helpWins() {
        assertEquals(LoadParse.Help, LoadArgs.parse(listOf("--file", "x.json", "--help"), emptyMap()))
        assertEquals(LoadParse.Help, LoadArgs.parse(listOf("-h"), emptyMap()))
    }

    @Test
    fun templateNeedsOnlyThePath() {
        assertEquals(
            LoadParse.Template(Path.of("carga.json")),
            LoadArgs.parse(listOf("--template", "carga.json"), emptyMap()),
        )
        assertEquals(
            LoadParse.Template(Path.of("carga.json")),
            LoadArgs.parse(listOf("--template=carga.json"), emptyMap()),
        )
    }

    @Test
    fun templateAndFileAreExclusive() {
        assertEquals(
            "Use --template ou --file, um só.",
            invalid(listOf("--template", "a.json", "--file", "b.json") + connection),
        )
        assertEquals("Use --template ou --file, um só.", invalid(listOf("--template", "a.json", "--check")))
        assertEquals("Informe --file ARQUIVO (ou --template ARQUIVO para gerar o modelo).", invalid(connection))
    }

    @Test
    fun fileNeedsServerAndAdminFromArgsOrEnvAndThePasswordFromEnv() {
        val c = ok(listOf("--file", "carga.json") + connection)
        assertEquals("https://hotel.exemplo.com", c.server.value)
        assertEquals("admin", c.adminLogin)
        assertEquals(Secret(adminPassword), c.adminPassword)
        assertNull(c.adminNewPassword)
        assertEquals(Path.of("carga.json"), c.file)
        assertFalse(c.checkOnly)
        val fromEnv =
            ok(
                listOf("--file", "carga.json"),
                env + ("ZENY_LOAD_SERVER" to "https://outro.exemplo.com") + ("ZENY_LOAD_ADMIN_LOGIN" to "admin.env"),
            )
        assertEquals("https://outro.exemplo.com", fromEnv.server.value)
        assertEquals("admin.env", fromEnv.adminLogin)
        val argWins = ok(listOf("--file", "carga.json") + connection, env + ("ZENY_LOAD_ADMIN_LOGIN" to "admin.env"))
        assertEquals("admin", argWins.adminLogin)
    }

    @Test
    fun missingConnectionPiecesAreUsageErrors() {
        assertEquals(
            "Falta --server (ou ZENY_LOAD_SERVER).",
            invalid(listOf("--file", "c.json", "--admin-login", "admin")),
        )
        assertEquals(
            "Falta --admin-login (ou ZENY_LOAD_ADMIN_LOGIN).",
            invalid(listOf("--file", "c.json", "--server", "https://hotel.exemplo.com")),
        )
        assertEquals(
            "Falta a senha do administrador em ZENY_LOAD_ADMIN_PASSWORD.",
            invalid(listOf("--file", "c.json") + connection, emptyMap()),
        )
    }

    @Test
    fun passwordsNeverComeFromTheCommandLineAndAreNotEchoed() {
        listOf("--admin-password", "--admin-new-password").forEach { option ->
            val secret = "FAKE-SENHA-NA-LINHA-1"
            listOf(listOf(option, secret), listOf("$option=$secret")).forEach { form ->
                val message = invalid(listOf("--file", "c.json") + connection + form)
                assertEquals(
                    "Senhas só por variável de ambiente (ZENY_LOAD_ADMIN_PASSWORD, ZENY_LOAD_ADMIN_NEW_PASSWORD).",
                    message,
                )
                assertFalse(secret in message)
            }
        }
        val loose = invalid(listOf("--file", "c.json", "FAKE-SOLTA-1") + connection)
        assertFalse("FAKE-SOLTA-1" in loose, loose)
    }

    @Test
    fun newPasswordIsOptionalFromEnv() {
        val c =
            ok(
                listOf("--file", "c.json") + connection,
                env + ("ZENY_LOAD_ADMIN_NEW_PASSWORD" to "FAKE-ADMIN-NOVA-1"),
            )
        assertEquals(Secret("FAKE-ADMIN-NOVA-1"), c.adminNewPassword)
    }

    @Test
    fun adminPasswordLengthIsCheckedWithoutEcho() {
        val short = "FAKE-curta"
        val message = invalid(listOf("--file", "c.json") + connection, mapOf("ZENY_LOAD_ADMIN_PASSWORD" to short))
        assertEquals("A senha em ZENY_LOAD_ADMIN_PASSWORD deve ter de 12 a 128 caracteres.", message)
        val newShort = mapOf("ZENY_LOAD_ADMIN_PASSWORD" to adminPassword, "ZENY_LOAD_ADMIN_NEW_PASSWORD" to short)
        assertEquals(
            "A senha em ZENY_LOAD_ADMIN_NEW_PASSWORD deve ter de 12 a 128 caracteres.",
            invalid(listOf("--file", "c.json") + connection, newShort),
        )
    }

    @Test
    fun checkValidatesWithoutWriting() {
        assertTrue(ok(listOf("--file", "c.json", "--check") + connection).checkOnly)
        assertEquals("--check só vale com --file.", invalid(listOf("--check") + connection))
    }

    @Test
    fun serverAddressIsCheckedLikeTheLogin() {
        fun server(url: String) = invalid(listOf("--file", "c.json", "--server", url, "--admin-login", "admin"))
        assertEquals(
            "Endereço sem criptografia fora da rede local. Use https://endereço.",
            server("http://hotel.exemplo.com"),
        )
        assertEquals(
            "Endereço inválido. Use https://endereço ou http://endereço:porta na rede local.",
            server("ftp://hotel.exemplo.com"),
        )
        assertEquals("Informe só o endereço e a porta, sem caminho.", server("https://hotel.exemplo.com/api"))
        val local = ok(listOf("--file", "c.json", "--server", "http://192.168.0.10:8088", "--admin-login", "admin"))
        assertEquals("http://192.168.0.10:8088", local.server.value)
    }

    @Test
    fun unknownOptionsAndMissingValuesAreUsageErrors() {
        assertEquals("Opção desconhecida: --nada.", invalid(listOf("--nada", "x")))
        assertEquals("Falta o valor de --file.", invalid(listOf("--file")))
        assertEquals("--check não leva valor.", invalid(listOf("--file", "c.json", "--check=sim") + connection))
    }

    // --- runLoadCli -------------------------------------------------------------------------------------------

    private class Run(
        val code: Int,
        val out: String,
        val err: String,
        val calls: List<Triple<LoadConfig, LoadFile, LoadSecretsResult.Ok>>,
    )

    private fun run(
        args: List<String>,
        env: Map<String, String> = this.env,
        result: Int = 0,
    ): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val calls = mutableListOf<Triple<LoadConfig, LoadFile, LoadSecretsResult.Ok>>()
        val code =
            runLoadCli(
                args,
                env,
                PrintStream(out, true, "UTF-8"),
                PrintStream(err, true, "UTF-8"),
            ) { c, f, s, report, refuse ->
                calls += Triple(c, f, s)
                report("carga simulada")
                refuse("recusa simulada")
                result
            }
        return Run(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8), calls)
    }

    private fun write(
        name: String,
        text: String,
    ): Path = dir.resolve(name).also { Files.writeString(it, text) }

    private val userEnv =
        env + ("ZENY_LOAD_USER_GOV_PASSWORD" to "FAKE-USUARIO-SENHA-1") + ("ZENY_LOAD_USER_GOV_PIN" to "1234")

    @Test
    fun templateWritesTheModelAndOpensNoSession() {
        val target = dir.resolve("carga.json")
        val r = run(listOf("--template", target.toString()), emptyMap())
        assertEquals(0, r.code, r.err)
        assertEquals(LoadTemplate.render(), Files.readString(target))
        assertTrue(r.calls.isEmpty())
        assertTrue("Modelo gravado" in r.out, r.out)
    }

    @Test
    fun templateNeverOverwrites() {
        val target = write("carga.json", "meu arquivo")
        val r = run(listOf("--template", target.toString()), emptyMap())
        assertEquals(1, r.code)
        assertEquals("meu arquivo", Files.readString(target))
        assertTrue("já existe" in r.err, r.err)
        assertTrue(r.calls.isEmpty())
    }

    @Test
    fun validFileRunsTheLoadWithConfigFileAndSecrets() {
        val file = write("carga.json", LoadSamples.full)
        val r = run(listOf("--file", file.toString()) + connection, userEnv, result = 0)
        assertEquals(0, r.code, r.err)
        val (config, loaded, secrets) = r.calls.single()
        assertEquals(file, config.file)
        assertEquals("CHECKOUT", loaded.cleaningTypes.single().code)
        assertEquals(Secret("FAKE-USUARIO-SENHA-1"), secrets.passwords["governanta.exemplo"])
        assertTrue("carga simulada" in r.out, r.out)
        assertTrue("recusa simulada" in r.err && "recusa simulada" !in r.out, r.err)
        assertEquals(1, run(listOf("--file", file.toString(), "--check") + connection, userEnv, result = 1).code)
    }

    @Test
    fun invalidFileIsRefusedWithEveryErrorAndNoLoad() {
        val file = write("carga.json", """{ "version": 2, "departments": [ { "nome": "X" } ] }""")
        val r = run(listOf("--file", file.toString()) + connection, userEnv)
        assertEquals(1, r.code)
        assertTrue(r.calls.isEmpty())
        assertTrue("nada foi gravado" in r.err, r.err)
        assertTrue("$.version: Versão não suportada; use 1." in r.err, r.err)
        assertTrue("$.departments[0].nome: Chave desconhecida." in r.err, r.err)
    }

    @Test
    fun missingUserSecretsGoToTheLoadAsPendingForTheSecondPhase() {
        val file = write("carga.json", LoadSamples.full)
        val r = run(listOf("--file", file.toString()) + connection, env)
        val (_, _, secrets) = r.calls.single()
        assertEquals(
            listOf("$.users[0].passwordEnv", "$.users[0].pinEnv"),
            secrets.missing.values
                .flatten()
                .map { it.path },
        )
        assertTrue("ZENY_LOAD_USER_GOV_PASSWORD" !in r.err, r.err)
    }

    @Test
    fun unreadableOrHugeFileIsRefused() {
        val missing = run(listOf("--file", dir.resolve("nao-existe.json").toString()) + connection, userEnv)
        assertEquals(1, missing.code)
        assertTrue("Não foi possível ler o arquivo de carga." in missing.err, missing.err)
        val huge =
            dir.resolve("grande.json").also {
                Files.write(it, ByteArray(LoadFileReader.MAX_BYTES + 10) { ' '.code.toByte() })
            }
        val r = run(listOf("--file", huge.toString()) + connection, userEnv)
        assertEquals(1, r.code)
        assertTrue("O arquivo passa de 1 MiB." in r.err, r.err)
        assertTrue(r.calls.isEmpty())
    }

    @Test
    fun helpAndUsageErrors() {
        val help = run(listOf("--help"), emptyMap())
        assertEquals(0, help.code)
        assertTrue("--template" in help.out && "ZENY_LOAD_ADMIN_PASSWORD" in help.out, help.out)
        assertEquals("", help.err)
        val bad = run(listOf("--nada"), emptyMap())
        assertEquals(2, bad.code)
        assertTrue("Opção desconhecida: --nada." in bad.err && "Uso: zeny-load" in bad.err, bad.err)
        assertEquals("", bad.out)
    }
}
