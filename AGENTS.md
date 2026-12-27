# AGENTS.md

ASTR は、AI と双子のように暮らすための Android アプリです。ゲームや動画の途中でも、画面に触れずに話せることを大事にします。

## 言葉

- 返答、文書、PR の説明、コミットメッセージの本文は日本語で書く。コードの識別子は英語で書く。
- 文書の 1 文は 60 字程度まで。1 段落は 3〜4 文までにし、段落の途中で改行しない。

## 約束

- `README.md`、`docs/design/concept-mindmap.md`、`docs/design/user-scenarios.md`、`docs/design/usecases.md` は初代から引き継いだ振る舞いの約束。書き換えない。変えたいときは人に提案する。
- 権限、ライブラリ、保存データの形、お金に関わる変更は、理由を PR に書き、人の OK を得る。
- API キー、署名鍵、`keystore.properties`、`local.properties`、`google-services.json` をコミットしない。
- `main` に直接コミットしない。マージは人が決める。

## 作り方

変える前に `docs/design/architecture.md` と `docs/design/architecture-base.md` を読む。必ず守ることは次のとおり。

- 判断は `:mind` に書く。`:mind` は Android、時計、乱数、入出力に触れない。
- 心は命令しない。`Posture` に「こうであるべき形」を足し、器官が差を埋める。
- 器官は、同じ形を何度渡されても何も起こさない。器官どうしは呼び合わない。
- 守りごとは、注意書きではなく、破った形を作れないようにして守る。
- だれが何をできるかは `Law` だけで決める。双子（AI）は信用しない。
- 呼び出し口は `Event.Called` を伝えるだけにする。入口ごとの処理を書かない。
- 判断の要らない決まった動きだけを、脊髄（`Spine.kt`）に載せる。様子を見て変わる動きは心に書く。
- 声、名前の待ち受け、割り込みに触れるときは `docs/design/voice-wake.md` を読む。

コードは Kotlin、画面は Jetpack Compose だけで書く。Hilt、KSP、Room は使わない。バージョンは `gradle/libs.versions.toml` にまとめる。

## 確かめ方

| 目的 | コマンド |
| --- | --- |
| 心のテスト（速い） | `./gradlew :mind:test` |
| 体のテスト | `./gradlew :app:testDebugUnitTest` |
| 組み立て、Lint、書式 | `./gradlew assembleDebug lintDebug ktlintCheck` |
| 書式を直す | `./gradlew ktlintFormat` |
| 画面を絵にして見る | `ASTR_PICTURES=<フォルダ> ./gradlew :app:testDebugUnitTest --tests '*WholeBodyTest'` |

- テスト名とコメントが日本語なので、`LC_ALL=C.UTF-8` で動かす。
- 振る舞いを足したら、場面のテストを書き、`LawsTest` のでたらめな出来事にも足す。
- バグは、再現するテストを書いてから直す。テストを無効にして通さない。
- 警告は、黙らせずに原因を直す。
- 振る舞いや部品を足したら、`docs/design/ledger.md` と `docs/design/core-parts.md` も直す。
