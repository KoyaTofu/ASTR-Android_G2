# 台帳

どの[ユースケース](usecases.md)が、二代目のどこにあり、どのテストで確かめているかの表です。ここにないユースケースは、まだ作っていません。

テストの列の `Talk`、`Quiet`、`Twin` は、`:mind` の `TalkTest`、`QuietTest`、`TwinTest` です。どれも `LawsTest` のでたらめな列にも入っています。

| 番号 | ユースケース | 場所 | テスト |
| --- | --- | --- | --- |
| UC1-1 | 声で話す | `VoiceRules`、`Homophones`、`TalkEar`、`Mouth` | Talk、`EarOrganTest` |
| UC1-2 | テキストで話す | `TalkRules`、`ui/conversation` | Talk、`WholeBodyTest` |
| UC1-3 | 続けて話す・途中で割り込む | `VoiceRules`、`Overhearing`、`InnerEar`、`SideWatch` | Talk、`EarOrganTest`、`SideWatchTest` |
| UC1-4 | 声とテキストの切り替え | `TalkRules` | Talk |
| UC1-5 | 返事の中身を考える | `Prompts`、`Brain` | Talk、`AnthropicTest` |
| UC1-6 | 会話を終える | `ToolRules`、`VoiceRules` | Talk |
| UC1-9 | 調べもの・学習相手 | `TalkRules`、`Prompts`、`Law`、`AnthropicStream` | Talk、`AnthropicTest`、`WholeBodyTest` |
| UC1-10 | 後からお知らせ（調べた答えだけ） | `TalkRules`、姿勢 `News`、`Notes` | Talk |
| UC2-1〜UC2-6 | はじめて使う日 | `TwinRules`、`ui/onboarding` | Twin、`WholeBodyTest` |
| - | 今いる場所で答える（天気、近くの店） | `Errands`、器官 `Scout`、`Whereabouts`、`Places` | `ErrandsTest`、`PlacesTest`、`WholeBodyTest` |
| UC2-7 | API キーの入力 | `TwinRules`、`ui/settings` | Twin、`AnthropicTest`、`WholeBodyTest` |
| UC2-8 | 今月の使用量 | `Self.kt` の `Money` | Twin |
| UC3-1 | 頼めば話し方が変わる | `ToolRules`、`TwinRules` | Twin |
| UC4-1 | 会話を議事録として保存 | `Shelf.kt`、器官 `Shelf` | Talk、`ShelfTest`、`WholeBodyTest` |
| UC4-2 | 記憶を会話に生かす | `ToolRules`、`Prompts` | Twin |
| UC4-3、UC4-4 | 記憶の棚を見る・直す・消す | `MemoryRules`、`ui/memory` | Twin |
| UC4-5 | 声で「忘れて」と頼む | `MemoryRules`、`Law` | Twin |
| UC5-1 | 時間割 | `TimetableMath`、`ui/timetable` | Quiet |
| UC5-9 | 声でタイマーをかける | `TimerRules`、`Spine`、`AlarmClock`、`Bell` | Quiet、`SomaTest` |
| UC6-1〜UC6-3 | 聞かないモード | `QuietRules`、`Spine` | Quiet、`SomaTest`、`WholeBodyTest` |
| UC6-4 | 聞いているときの表示 | 姿勢 `Standing`、`Footing` | Quiet、`WholeBodyTest` |
| UC8-1 | アプリを開いて話す | `ui/conversation` | `WholeBodyTest` |
| UC8-2 | 既定アシスタント・電源ボタン長押し | `door/CallActivity` | 実機で確かめる |
| UC8-3 | ウェイクワード（名前で呼ぶ） | `TwinRules`、`InnerEar` | Twin、`NameMatcherTest`、`EarOrganTest` |
| UC8-5 | クイック設定のタイル（ウィジェットとイヤホンは後） | `door/TalkTile` | 実機で確かめる |
| UC10-1 | 録音を残さない | `InnerEar`、`TalkEar` | 録音をファイルに書くコードがない |
