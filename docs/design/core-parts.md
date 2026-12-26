# コア部品一覧

[ユースケース一覧](usecases.md)が使う C の番号が、二代目ではどこにあるかの対応表です。番号と意味は初代と同じです。

| 番号 | 部品 | 二代目での場所 | 状態 |
| --- | --- | --- | --- |
| C1-1 | クラウドの LLM を呼ぶ | 器官 `Brain`、`Anthropic` | ある |
| C1-2 | 双子への指示を組み立てる | 心 `TwinPrompt`、`Prompts` | ある |
| C1-3 | 会話の文脈を管理する | 心 `Prompts`、`TalkRules` | ある |
| C1-4 | 記憶から関係するものを取り出す | 心 `ToolRules` | ある |
| C1-5 | 道具の呼び出し | 心 `ToolShapes`、`ToolRules`、`Law` | ある |
| C1-6 | 実行前の確認 | 心 `Forgetting`、`Answer.NeedsConfirmation` | ある |
| C1-7 | AI が答えられないときの予備 | 心 `FallbackLines` | ある |
| - | インターネットで調べる | 器官 `Anthropic`、`AnthropicStream`、心 `TalkRules` | ある（Anthropic の Web 検索を使う。二代目で足した） |
| - | 今いる場所を見て、近くの店を探す | 姿勢 `errands`、器官 `Scout`、`Whereabouts`、`Places`、心 `Errands` | ある（Google の Places API を使う。二代目で足した） |
| C1-8 | AI の使用量を数える | 心 `Money` | ある |
| C2-1 | 音声認識 | 器官 `TalkEar` | ある |
| C2-2 | 音声合成 | 器官 `Mouth`、`Speech` | ある |
| C2-3 | 話し始め・話し終わりの検出 | `TalkEar`、`SideWatch`（割り込み）、心 `VoiceRules`、`Overhearing` | ある（割り込みは実機で確かめる） |
| C2-4 | マイク管理 | 姿勢 `Ear`、器官 `EarOrgan` | ある |
| C2-5 | 音の出口の管理と機械音 | 器官 `Manners`、`Bell`、`Mouth` | ある |
| C2-6 | ウェイクワードの検出 | 器官 `InnerEar` | ある（[名前で呼ぶ仕組み](voice-wake.md)） |
| C2-7 | 声の照合 | - | 後 |
| C3-1 | モード管理 | 心 `World.mode`、`QuietRules` | ある |
| C3-2 | 時間割の計算 | 心 `TimetableMath` | ある |
| C3-3 | 決めた時刻に動かす | 姿勢 `alarms`、器官 `AlarmClock`、脊髄 `Spine` | ある |
| C3-4 | ロック画面の上に全画面で出す | - | 後 |
| C3-5 | 常駐サービス | 器官 `Footing`、`StandingService`、`RingService` | ある |
| C3-6 | 条件つきの定期処理 | - | 後 |
| C3-7 | 端末の状態の監視 | `Feelers` | ある（ネットと権限のみ） |
| C4-1 | 端末内の保存 | 姿勢 `shelf`、器官 `Shelf` | ある（データベースは使わない） |
| C4-2 | 保存データの暗号化 | `KeystoreLock` | ある |
| C4-3 | ユーザー情報の更新履歴 | 心 `Memory.learnedAt` | ある（知った日のみ） |
| C4-4 | 暗号化ファイルへの書き出しと読み込み | - | 後 |
| C4-5 | 使用量の計測 | - | 後 |
| C4-6 | ネットが戻るまでの送信待ち | - | 後（今は「もう一度送る」で送り直す） |
| C5-1 | 天気 | 心 `TalkRules`、`Errands` | ある（Web 検索で答える。今いる所の天気も分かる） |
| C5-2、C5-3 | カレンダー、他アプリの通知 | - | 後 |
| C5-4 | ASTR 自身の通知 | 器官 `Notes`、`Footing` | ある |
| C5-5 | 権限の確認と案内 | `Feelers`、`ui/Permissions` | ある |
| C6-1〜C6-6 | 設定、会話、時間割、記憶、聞かないモード、タイマーの置き場 | 心 `Self`、`Day` | ある（世界の一部） |
