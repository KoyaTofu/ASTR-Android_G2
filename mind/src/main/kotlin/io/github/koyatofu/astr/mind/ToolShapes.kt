package io.github.koyatofu.astr.mind

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** AI が選べる分類。話し方は、記憶ではなく [CHANGE_SPEECH] で変える。 */
internal val TWIN_CATEGORIES = MemoryCategory.entries - MemoryCategory.STYLE
internal const val MAX_QUIET_MINUTES = 24 * 60
internal const val MAX_READ = 20
internal const val MAX_FOUND = 20

internal val END_CONVERSATION = LlmTool(
    name = "end_conversation",
    description = "声の会話を終える。ユーザーが会話を終える意思を示したときだけ使う。",
    inputSchema = schema("sleep") {
        putJsonObject("sleep") {
            put("type", "boolean")
            put("description", "ユーザーがこれから寝るなら true、寝ないなら false")
        }
    }
)

internal val FIX_HEARING = LlmTool(
    name = "fix_hearing",
    description = "「声」の発言が同じ読みの別の言葉に化けていたとき、画面と議事録の字を直す。" +
        "返事を全部書き終えた後に、続けて 1 回だけ使う。返事より先には使わない。" +
        "化けていなければ使わない。使ったことは、返事で言わない。",
    inputSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("fixes") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        line("heard", "化けた所。発言にある字のまま。例：理住む")
                        line("meant", "正しい字。例：リズム")
                        line("reading", "正しい言葉の読み。ひらがなだけ。例：りずむ")
                    }
                    putJsonArray("required") {
                        add("heard")
                        add("meant")
                        add("reading")
                    }
                }
            }
        }
        putJsonArray("required") { add("fixes") }
    }
)

/** 返事を言い終えていれば、結果を聞かずに終えてよい道具。頭脳をもう一度呼ばずに済む。 */
internal val LAST_TOOLS = setOf(END_CONVERSATION.name, FIX_HEARING.name)

internal val START_QUIET_MODE = LlmTool(
    name = "start_quiet_mode",
    description = "聞かないモードを始める。マイクを閉じ、声も出さなくなる。" +
        "「しばらく聞かないで」「1 時間黙ってて」「7 時まで聞かないで」などと頼まれたときに使う。" +
        "minutes と until のどちらも渡さなければ、相手が解除するまで続く。" +
        "もう聞かないモード中でも、後から言われた長さや時刻で上書きする。" +
        "解除は AI からはできない。頼まれたら、画面か通知の「解除」を押すよう伝える。",
    inputSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("minutes") {
                put("type", "integer")
                put("description", "今から何分間か。1〜$MAX_QUIET_MINUTES")
            }
            putJsonObject("until") {
                put("type", "string")
                put("description", "何時までか。24 時間の「時:分」。例の形は HH:mm")
            }
        }
    }
)
internal val START_TIMER = LlmTool(
    name = "start_timer",
    description = "タイマーをかける。「3 分計って」「10 分たったら教えて」などと頼まれたときに使う。" +
        "時間が来ると、機械音で知らせる。何時に鳴らすかを決めるアラームではない。",
    inputSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("seconds") {
                put("type", "integer")
                put("description", "長さ（秒）。1 以上")
            }
            putJsonObject("label") {
                put("type", "string")
                put("description", "何のタイマーか。20 字まで。言われなければ渡さない")
            }
        }
        putJsonArray("required") { add("seconds") }
    }
)
internal val STOP_TIMER = LlmTool(
    name = "stop_timer",
    description = "タイマーを止めるか、やめる。id を渡さなければ、鳴っているものだけを全部止める。" +
        "まだ鳴っていないものをやめるときは、id を渡す。どれか分からなければ、先に聞く。",
    inputSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("id") {
                put("type", "integer")
                put("description", "動いているタイマーの番号")
            }
        }
    }
)

internal val CHANGE_SPEECH = LlmTool(
    name = "change_speech",
    description = "話し方や返し方を、この先ずっと変える。" +
        "「タメ口でいいよ」「関西弁で話して」「もっと短く話して」などと頼まれたら、聞き返さずに使う。" +
        "変えるものだけを渡し、空の文字を渡すと、なしに戻る。" +
        "「今日だけ短く」「今日はただ聞いてほしい」のような一時の頼みには使わず、その会話の中で応える。",
    inputSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("politeness") {
                put("type", "string")
                put("description", "口調。NONE 決めない、POLITE 敬語、CASUAL タメ口")
                putJsonArray("enum") { Politeness.entries.forEach { add(it.name) } }
            }
            line("dialect", "方言。頼まれた言葉のまま。20 字まで")
            line("call_me", "ユーザーの呼び方。20 字まで")
            line(
                "reply_note",
                "返し方の好み。今の文があれば、それと合わせて 1 つの文にする。100 字まで"
            )
        }
    }
)

private fun JsonObjectBuilder.line(name: String, description: String) {
    putJsonObject(name) {
        put("type", "string")
        put("description", description)
    }
}

internal val REMEMBER = LlmTool(
    name = "remember",
    description = "ユーザーについて、この先の会話で役に立つことを 1 つ覚える。" +
        "名前、好み、人間関係、目標、生活リズムなどを聞いたときに、自分から使う。" +
        "話し方や返し方の好みには使わず、change_speech を使う。" +
        "その場かぎりのことや、もう覚えていることには使わない。" +
        "似たことを覚えていそうなら、先に list_memories で確かめ、あれば revise_memory で直す。" +
        "パスワード、カードや口座の番号、API キーは、頼まれても覚えない。" +
        "覚えたら、返事の中で軽く触れるだけにする。",
    inputSchema = schema("category", "title", "text") {
        category()
        title()
        text()
        always()
    }
)
internal val REVISE = LlmTool(
    name = "revise_memory",
    description = "覚えていることが間違っていたり、変わったりしたときに直す。" +
        "「前のに戻して」と言われたら、前の文を text に渡す。文を変えるときは、title も渡す。",
    inputSchema = schema("id", "category", "text") {
        id()
        category()
        title()
        text()
        always()
    }
)
internal val LIST = LlmTool(
    name = "list_memories",
    description = "ある種類の、覚えていることの番号と見出しを見る。",
    inputSchema = schema("category") {
        category(MemoryCategory.entries)
        putJsonObject("skip") {
            put("type", "integer")
            put("description", "新しいほうから飛ばす件数。続きを見るときに使う")
        }
    }
)
internal val READ = LlmTool(
    name = "read_memories",
    description = "番号で選んだ、覚えていることの中身を読む。一度に $MAX_READ 件まで。",
    inputSchema = schema("ids") { numbers("ids", "覚えていることの番号") }
)
internal val FIND = LlmTool(
    name = "find_messages",
    description = "これまでの会話の議事録から、言葉が入った行を新しい順に探す。1 回に $MAX_FOUND 行まで。" +
        "前に話したことを聞かれたときと、forget で忘れる行を選ぶときに使う。",
    inputSchema = schema("words") {
        putJsonObject("words") {
            put("type", "array")
            put("description", "探す言葉。どれか 1 つでも入っていれば見つかる。言いかえも入れる")
            putJsonObject("items") { put("type", "string") }
        }
        putJsonObject("before") {
            put("type", "integer")
            put("description", "この番号より前だけを探す。続きを見るときに使う")
        }
    }
)
internal val FORGET = LlmTool(
    name = "forget",
    description = "「それ忘れて」と頼まれたときに使う。すぐには忘れず、画面に中身を出して確認待ちになる。" +
        "先に list_memories と find_messages で、その話の記憶と、議事録の行を全部探す。" +
        "関係のない行は入れない。使った後に、忘れていいかを聞く。どの話か分からなければ、先に聞く。",
    inputSchema = schema {
        numbers("memory_ids", "忘れる、覚えていることの番号。なければ空にする")
        numbers("message_ids", "忘れる、議事録の行の番号。なければ空にする")
    }
)
internal val CONFIRM = LlmTool(
    name = "confirm_forget",
    description = "忘れていいかを聞いた後に、ユーザーがはっきり「いい」と答えたときだけ使う。",
    inputSchema = schema {}
)
internal val CANCEL = LlmTool(
    name = "cancel_forget",
    description = "忘れていいかを聞いた後に、ユーザーが「やめて」と答えたときに使う。",
    inputSchema = schema {}
)

internal val CURRENT_AREA = LlmTool(
    name = "current_area",
    description = "ユーザーが今いる市区町村の名前を調べる。" +
        "「ここの天気は？」のように、今いる所で答えが変わることを聞かれたときだけ使う。" +
        "地域の名前を言われたときや、場所に関わらない話では使わない。" +
        "天気などは、この結果の地域を入れて、続けてインターネットで調べる。",
    inputSchema = schema {}
)
internal val FIND_NEARBY = LlmTool(
    name = "find_nearby",
    description = "ユーザーが今いる所の近くで、店や施設を探す。名前、住所、距離が分かる。" +
        "「近くのコンビニは？」のように、近くの店や施設を聞かれたときだけ使う。" +
        "営業時間、評価、値段は分からない。同じ頼みで何度も使わない。",
    inputSchema = schema("query") {
        line("query", "探すもの。短い言葉だけにする。例：コンビニ、ラーメン、薬局")
    }
)

private fun schema(vararg required: String, properties: JsonObjectBuilder.() -> Unit) =
    buildJsonObject {
        put("type", "object")
        putJsonObject("properties", properties)
        putJsonArray("required") { required.forEach { add(it) } }
    }

private fun JsonObjectBuilder.id() {
    putJsonObject("id") {
        put("type", "integer")
        put("description", "覚えていることの番号")
    }
}

private fun JsonObjectBuilder.numbers(name: String, description: String) {
    putJsonObject(name) {
        put("type", "array")
        put("description", description)
        putJsonObject("items") { put("type", "integer") }
    }
}

private fun JsonObjectBuilder.title() {
    putJsonObject("title") {
        put("type", "string")
        put("description", "見出し。後で一覧から選べるように、何の話かを 20 字くらいで書く")
    }
}

private fun JsonObjectBuilder.always() {
    putJsonObject("always") {
        put("type", "boolean")
        put(
            "description",
            "本人の名前や、食べ物のアレルギーのように、どの会話でも要ることだけ true にする"
        )
    }
}

private fun JsonObjectBuilder.text() {
    putJsonObject("text") {
        put("type", "string")
        put("description", "覚える文。1 つのことを、後で読んで分かる短い文にする。200 字まで")
    }
}

private fun JsonObjectBuilder.category(choices: List<MemoryCategory> = TWIN_CATEGORIES) {
    putJsonObject("category") {
        put("type", "string")
        put(
            "description",
            "BASIC 基本情報、PREFERENCE 好み、RELATION 人間関係、" +
                "GOAL 目標、RHYTHM 生活リズム、OTHER そのほか" +
                if (MemoryCategory.STYLE in choices) "、STYLE 話し方" else ""
        )
        putJsonArray("enum") { choices.forEach { add(it.name) } }
    }
}

/** 道具の一覧。毎回同じ順で送り、キャッシュを外さない。 */
internal val TOOLS = listOf(
    END_CONVERSATION, FIX_HEARING, START_QUIET_MODE, START_TIMER, STOP_TIMER, CHANGE_SPEECH,
    REMEMBER, REVISE, FORGET, CONFIRM, CANCEL, LIST, READ, FIND, CURRENT_AREA, FIND_NEARBY
)

/** 体が見てくるまで、結果を待つ道具。 */
internal val ERRAND_TOOLS = setOf(CURRENT_AREA.name, FIND_NEARBY.name)

/** 読むだけで、何も変えない道具。 */
internal val READING_TOOLS = setOf(LIST.name, READ.name, FIND.name)

/** 使えば、結果を見て「覚えた」と言ってよい道具。 */
internal val RECORDING_TOOLS = setOf(REMEMBER.name, REVISE.name, CHANGE_SPEECH.name)
