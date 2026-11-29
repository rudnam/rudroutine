package com.rudnam.routine.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/**
 * The server's messages (refusals) are written in English. In Japanese, the
 * known ones are translated, as the website does (serverText in
 * web/src/i18n.tsx; this table follows jaServer in web/src/locales/ja.ts).
 * A pattern's {name} matches anything.
 */
object ServerText {
    fun translate(message: String, locale: Locale): String {
        // The server writes them in lower case, as phrases; the app shows them as sentences.
        if (locale.language != "ja") return message.replaceFirstChar { it.titlecase(locale) }
        JA[message]?.let { return it }
        for (p in patterns) {
            val m = p.regex.matchEntire(message) ?: continue
            return Regex("\\{(\\w+)\\}").replace(p.translated) { r ->
                m.groupValues.getOrElse(p.names.indexOf(r.groupValues[1]) + 1) { "" }
            }
        }
        return message.replaceFirstChar { it.titlecase(locale) }
    }

    private class Pattern(val regex: Regex, val names: List<String>, val translated: String)

    private val patterns: List<Pattern> by lazy {
        JA.filterKeys { '{' in it }.map { (en, ja) ->
            val names = mutableListOf<String>()
            val source = en.split(Regex("(?=\\{\\w+\\})|(?<=\\})")).joinToString("") { part ->
                if (Regex("^\\{\\w+\\}$").matches(part)) {
                    names += part.drop(1).dropLast(1)
                    "(.+?)"
                } else {
                    Regex.escape(part)
                }
            }
            Pattern(Regex(source), names, ja)
        }
    }

    internal val JA: Map<String, String> = mapOf(
        "sign in required" to "ログインしてください",
        "session expired; sign in again" to "セッションの有効期限が切れました。もう一度ログインしてください",
        "too many attempts; wait a minute and try again" to "試行回数が多すぎます。1分ほど待ってからもう一度お試しください",
        "enter a valid email address" to "有効なメールアドレスを入力してください",
        "sign-up is closed on this server" to "このサーバーでは新規登録を受け付けていません",
        "password must be {min} to {max} characters" to "パスワードは{min}〜{max}文字にしてください",
        "an account with this email already exists" to "このメールアドレスのアカウントはすでにあります",
        "email or password is incorrect" to "メールアドレスまたはパスワードが正しくありません",
        "that sign-in took too long; try again" to "ログインに時間がかかりすぎました。もう一度お試しください",
        "the password is incorrect" to "パスワードが違います",
        "a name must be 1 to {max} characters" to "名前は1〜{max}文字にしてください",
        "a new routine can have up to {max} items" to "新しいルーティンの項目は{max}個までです",
        "weekdays must be numbers from 1 (Monday) to 7 (Sunday)" to "曜日は1（月曜）〜7（日曜）の数字にしてください",
        "a routine needs at least one day of the week" to "ルーティンには曜日が1日以上必要です",
        "no such routine" to "ルーティンが見つかりません",
        "no such item" to "項目が見つかりません",
        "day must be today or one of the last {n} days" to "日付は今日か、過去{n}日以内にしてください",
        "the routine's items have changed; reload and try again" to "ルーティンの項目が変わりました。再読み込みしてもう一度お試しください",
        "not found" to "見つかりません",
    )
}

/** A message from the server, in the app's language. */
@Composable
fun serverText(message: String): String = ServerText.translate(message, LocalConfiguration.current.locales[0])
