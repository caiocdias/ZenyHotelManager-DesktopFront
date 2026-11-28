package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.HotelApi
import com.zeny.desktop.sdk.client.IamApi
import de.quati.kotlin.util.Option
import java.time.DateTimeException
import java.time.ZoneId

/** Maior página que o contrato aceita: os nomes vêm inteiros, com o mínimo de idas ao servidor. */
private const val USERS_PAGE_SIZE = 200

/** O usuário corrente; `permissions` são só os códigos, e quem decide é o servidor (`403` tratado em cada ação). */
data class Me(
    val userId: String,
    val login: String,
    val name: String,
    val permissions: Set<String>,
)

/** Id → nome dos usuários, o único dado do `UserResponse` que sai do `core`. O `toString` mostra só a contagem. */
class UserNames internal constructor(
    private val names: Map<String, String>,
) {
    fun nameOf(userId: String): String? = names[userId]

    override fun toString(): String = "UserNames(count=${names.size})"
}

class AccountFacade internal constructor(
    private val iam: IamApi,
    private val executor: ApiExecutor,
) {
    suspend fun me(): Me {
        val response = executor.execute { iam.getMe(it.headers) }.value
        return Me(
            userId = response.userId.toString(),
            login = response.login,
            name = response.name,
            permissions = response.permissions.map { it.code }.toSet(),
        )
    }

    /** Os nomes de todos os usuários, página a página; exige `iam.users.read` (sem ela, o `403` sobe tipado). */
    suspend fun userNames(): UserNames {
        val pager =
            CursorPager(USERS_PAGE_SIZE) { cursor, limit ->
                val page = executor.execute { iam.listUsers(cursor, limit, it.headers) }.value
                val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
                Page(page.items.map { it.id.toString() to it.name }, next)
            }
        val all = mutableMapOf<String, String>()
        while (pager.hasMore) all += pager.next()
        return UserNames(all)
    }
}

/** `tradeName` é nulo enquanto o hotel não foi configurado (ou o servidor o devolve nulo). */
data class HotelInfo(
    val tradeName: String?,
    val configured: Boolean,
    val logoFileId: String? = null,
)

/** O dia operacional e o fuso do hotel; `zone` é nulo quando o servidor não manda um fuso válido (nunca o da JVM). */
data class BusinessDay(
    val date: BusinessDate,
    val zone: ZoneId?,
)

/** As duas leituras são separadas: um `403` em `hotel()` não impede `businessDate()`. */
class HotelFacade internal constructor(
    private val hotel: HotelApi,
    private val executor: ApiExecutor,
) {
    suspend fun hotel(): HotelInfo {
        val response = executor.execute { hotel.getHotel(it.headers) }.value
        return HotelInfo(
            tradeName = (response.tradeName as? Option.Some)?.value?.takeIf { it.isNotBlank() },
            configured = response.configured,
            logoFileId = (response.logoFileId as? Option.Some)?.value?.toString(),
        )
    }

    /** Data ilegível é resposta incompatível; a causa leva só o tipo da falha, nunca o texto da data. */
    suspend fun businessDate(): BusinessDate {
        val text = executor.execute { hotel.getBusinessDate(it.headers) }.value.businessDate
        return try {
            BusinessDate.parse(text)
        } catch (e: IllegalArgumentException) {
            throw ApiError.IncompatibleResponse(ResponseFormatException(e))
        }
    }

    /** Uma chamada só: data ilegível é resposta incompatível; fuso ausente, em branco ou inválido vira `null`. */
    suspend fun businessDay(): BusinessDay {
        val response = executor.execute { hotel.getBusinessDate(it.headers) }.value
        val date =
            try {
                BusinessDate.parse(response.businessDate)
            } catch (e: IllegalArgumentException) {
                throw ApiError.IncompatibleResponse(ResponseFormatException(e))
            }
        val zone =
            try {
                response.timezone.takeIf { it.isNotBlank() }?.let(ZoneId::of)
            } catch (_: DateTimeException) {
                null
            }
        return BusinessDay(date, zone)
    }
}
