package dev.joyson.aiworkbench.authserver.authorization

import dev.joyson.aiworkbench.authserver.AuthorizationServerPaths
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2RefreshToken
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository
import java.security.MessageDigest
import java.security.Principal
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * 발급한 인가를 DB 에 둔다. 인가 서버 라이브러리의 JDBC 저장소를 쓰지 않고 직접 구현한 것이다.
 *
 * 라이브러리의 저장소는 토큰 원문 · 접근 토큰 · 인가 요청 전체와 로그인 정보를 JSON 으로 통째로 둔다.
 * 여기서는 다시 대조해야 하는 값만 둔다 — 토큰은 해시, 접근 토큰은 두지 않는다. 열의 이유는 `V23__oauth2_authorization.sql`.
 *
 * ### 같은 인가를 동시에 고치지 못하게 한다 (낙관적 잠금)
 *
 * 라이브러리는 인가를 읽고 → 유효한지 검사하고 → 고쳐서 저장한다. 세 단계 사이를 묶는 것이 없어서, 같은 인가 코드나
 * 같은 리프레시 토큰이 동시에 두 번 오면 둘 다 "유효" 로 읽고 둘 다 토큰을 만든 뒤 마지막 저장이 이긴다.
 * 그래서 읽을 때 `version` 을 인가의 속성으로 실어 두고, 저장은 **그 버전일 때만** 한다. 먼저 저장한 요청이 버전을
 * 올렸으면 늦은 요청의 저장은 0행이 되어 `invalid_grant` 로 거절된다. 판정은 DB 의 한 문장이 하므로
 * 앱 인스턴스가 여럿이어도 같다.
 *
 * ### 원문을 모르는 토큰
 *
 * 저장된 인가를 읽으면 토큰의 원문을 알 수 없다. 라이브러리는 읽은 인가를 고쳐 다시 `save` 하므로,
 * 읽을 때 토큰 값 자리에 해시를 넣고 같은 해시를 토큰의 메타데이터 [STORED_HASH] 에도 둔다.
 * `save` 는 **값이 그 메타데이터와 같을 때만** 이미 해시인 것으로 본다. 값이 원문이면 해시하는데,
 * `findByToken` 이 찾은 토큰의 값 자리에 받은 원문을 실어 두어도 해시는 같은 값이 된다.
 *
 * - 메타데이터는 서버 안에서만 오간다. 밖에서 들어온 값(`findByToken`)은 어떤 모양이든 원문으로 보고 해시한다.
 * - 라이브러리는 같은 종류의 새 토큰에 옛 토큰의 메타데이터를 물려준다. 그래서 메타데이터가 있다는 것만으로는
 *   읽은 토큰이라고 볼 수 없고, 값까지 같아야 한다.
 */
class JdbcAuthorizationService(
    private val jdbc: JdbcOperations,
    private val registeredClients: RegisteredClientRepository,
) : OAuth2AuthorizationService {

    override fun save(authorization: OAuth2Authorization) {
        val version = authorization.getAttribute<Long>(VERSION)
        val request = checkNotNull(authorization.getAttribute<OAuth2AuthorizationRequest>(OAuth2AuthorizationRequest::class.java.name)) {
            "인가 요청이 없는 인가는 저장하지 않는다 — 인가 코드 흐름만 받는다"
        }
        val code = authorization.getToken(OAuth2AuthorizationCode::class.java)
        val refresh = authorization.refreshToken
        // 새 인가는 식별 열까지 넣고, 읽은 인가는 읽은 버전일 때만 고친다.
        val values = arrayOf(
            request.redirectUri,
            request.state,
            authorization.authorizedScopes.joinToString(" "),
            request.additionalParameters[PkceParameterNames.CODE_CHALLENGE],
            request.additionalParameters[PkceParameterNames.CODE_CHALLENGE_METHOD],
            code?.let(::storedHashOf),
            code?.token?.issuedAt?.let(::utc),
            code?.token?.expiresAt?.let(::utc),
            code?.isInvalidated ?: false,
            refresh?.let(::storedHashOf),
            refresh?.token?.issuedAt?.let(::utc),
            refresh?.token?.expiresAt?.let(::utc),
            refresh?.isInvalidated ?: false,
        )
        val changed = if (version == null) {
            jdbc.update(INSERT, authorization.id, authorization.registeredClientId, authorization.principalName, *values)
        } else {
            jdbc.update(UPDATE, *values, authorization.id, version)
        }
        // 읽은 뒤 다른 요청이 먼저 저장했다. 이 요청이 만든 토큰은 응답으로 나가지 않는다.
        if (changed == 0) {
            throw OAuth2AuthenticationException(OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT, "이미 처리된 요청이다", null))
        }
    }

    override fun remove(authorization: OAuth2Authorization) {
        jdbc.update("delete from oauth2_authorization where id = ?", authorization.id)
    }

    override fun findById(id: String): OAuth2Authorization? = find("id", id)

    /**
     * 받은 값은 어떤 모양이든 원문으로 보고 해시해 찾는다.
     *
     * 찾은 토큰의 값 자리에는 받은 원문을 다시 싣는다. 라이브러리는 찾은 인가에서 원문으로 토큰을 꺼내는
     * 경로가 있어서(폐기), 해시가 실려 있으면 그 토큰을 찾지 못한다.
     *
     * 접근 토큰은 저장하지 않으므로 찾을 수 없다. 접근 토큰을 조회하는 엔드포인트는 막혀 있고,
     * 폐기 요청에 접근 토큰이 오면 라이브러리가 "없음" 으로 받아 성공으로 답한다.
     */
    override fun findByToken(token: String, tokenType: OAuth2TokenType?): OAuth2Authorization? {
        val hash = sha256(token)
        val byCode = { find(CODE_HASH, hash, token) }
        val byRefresh = { find(REFRESH_HASH, hash, token) }
        return when (tokenType?.value) {
            OAuth2ParameterNames.CODE -> byCode()
            OAuth2TokenType.REFRESH_TOKEN.value -> byRefresh()
            null -> byCode() ?: byRefresh()
            else -> null
        }
    }

    /** [column] 으로 찾는다. 원문 [raw] 를 주면 그 열의 토큰 값 자리에 해시 대신 원문을 싣는다. */
    private fun find(column: String, value: String, raw: String? = null): OAuth2Authorization? =
        jdbc.query("select * from oauth2_authorization where $column = ?", { rs, _ -> read(rs, raw?.let { column to it }) }, value)
            .firstNotNullOfOrNull { it }

    private fun read(rs: ResultSet, matched: Pair<String, String>?): OAuth2Authorization? {
        // 등록이 사라진 클라이언트의 인가는 없는 것으로 본다.
        val client = registeredClients.findById(rs.getString("registered_client_id")) ?: return null
        val principalName = rs.getString("principal_name")
        val scopes = rs.getString("scopes").split(" ").filter { it.isNotEmpty() }.toSet()

        val request = OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri(AuthorizationServerPaths.AUTHORIZATION)
            .clientId(client.clientId)
            .redirectUri(rs.getString("redirect_uri"))
            .scopes(scopes)
            .state(rs.getString("state"))
            .additionalParameters {
                it[PkceParameterNames.CODE_CHALLENGE] = rs.getString("code_challenge")
                it[PkceParameterNames.CODE_CHALLENGE_METHOD] = rs.getString("code_challenge_method")
            }
            .build()

        val builder = OAuth2Authorization.withRegisteredClient(client)
            .id(rs.getString("id"))
            .attribute(VERSION, rs.getLong("version"))
            .principalName(principalName)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .authorizedScopes(scopes)
            .attribute(OAuth2AuthorizationRequest::class.java.name, request)
            // 토큰을 만들 때 쓰는 것은 이름(`sub`)뿐이다.
            .attribute(Principal::class.java.name, UsernamePasswordAuthenticationToken.authenticated(principalName, null, emptyList()))

        rs.getString(CODE_HASH)?.let { hash ->
            val code = OAuth2AuthorizationCode(valueOf(CODE_HASH, hash, matched), instant(rs, "authorization_code_issued_at"), instant(rs, "authorization_code_expires_at"))
            builder.token(code) {
                it[OAuth2Authorization.Token.INVALIDATED_METADATA_NAME] = rs.getBoolean("authorization_code_invalidated")
                it[STORED_HASH] = hash
            }
        }
        rs.getString(REFRESH_HASH)?.let { hash ->
            val refresh = OAuth2RefreshToken(valueOf(REFRESH_HASH, hash, matched), instant(rs, "refresh_token_issued_at"), instant(rs, "refresh_token_expires_at"))
            builder.token(refresh) {
                it[OAuth2Authorization.Token.INVALIDATED_METADATA_NAME] = rs.getBoolean("refresh_token_invalidated")
                it[STORED_HASH] = hash
            }
        }
        return builder.build()
    }

    /** 이 열로 찾았으면 받은 원문을, 아니면 해시를. 어느 쪽이든 `save` 에서 같은 해시가 된다. */
    private fun valueOf(column: String, hash: String, matched: Pair<String, String>?): String =
        if (matched?.first == column) matched.second else hash

    /** 읽은 토큰이면 DB 에 있던 해시를, 새로 발급한 토큰이면 원문의 해시를. */
    private fun storedHashOf(token: OAuth2Authorization.Token<*>): String {
        val stored = token.getMetadata<String>(STORED_HASH)
        val value = token.token.tokenValue
        return if (stored != null && stored == value) stored else sha256(value)
    }

    private fun instant(rs: ResultSet, column: String): Instant = checkNotNull(rs.getObject(column, OffsetDateTime::class.java)).toInstant()

    private fun utc(instant: Instant): OffsetDateTime = OffsetDateTime.ofInstant(instant, ZoneOffset.UTC)

    private companion object {
        /** 읽은 토큰의 메타데이터에 두는, DB 에 있던 해시. 토큰 값이 이것과 같으면 그 토큰은 읽은 그대로다. */
        const val STORED_HASH = "workbench.stored-hash"

        const val CODE_HASH = "authorization_code_hash"
        const val REFRESH_HASH = "refresh_token_hash"

        /** 읽은 시점의 행 버전. 인가의 속성으로 실려 `save` 까지 간다. 없으면 새 인가다. */
        const val VERSION = "workbench.authorization.version"

        const val INSERT = """
            insert into oauth2_authorization (
                id, registered_client_id, principal_name,
                redirect_uri, state, scopes, code_challenge, code_challenge_method,
                authorization_code_hash, authorization_code_issued_at, authorization_code_expires_at, authorization_code_invalidated,
                refresh_token_hash, refresh_token_issued_at, refresh_token_expires_at, refresh_token_invalidated
            ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """

        /** 읽은 버전일 때만 고치고 버전을 올린다. 갱신된 행이 0 이면 다른 요청이 먼저 저장한 것이다. */
        const val UPDATE = """
            update oauth2_authorization set
                redirect_uri = ?, state = ?, scopes = ?, code_challenge = ?, code_challenge_method = ?,
                authorization_code_hash = ?, authorization_code_issued_at = ?, authorization_code_expires_at = ?, authorization_code_invalidated = ?,
                refresh_token_hash = ?, refresh_token_issued_at = ?, refresh_token_expires_at = ?, refresh_token_invalidated = ?,
                version = version + 1
            where id = ? and version = ?
        """

        /** SHA-256 16진수. */
        fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
