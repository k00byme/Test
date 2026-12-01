package app.k00byme.chessassistant

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val EXTENSION_CLASS = "Lapp/k00byme/chessassistant/extension/MobileScriptAssistant;"

@Suppress("unused")
val chessAssistantPatch = patch(
    name = "BEST Chess Assistant 14.5.5",
    description = "Android adaptation of Ech0's BEST Cheat 14.5.5 userscript with a floating mobile bubble, Stockfish 19, Maia-3, move grading, humanization and live board assistance.",
    default = true
) {
    compatibleWith(Constants.CHESS_COM_COMPATIBILITY)
    extendWith("extensions/extension.mpe")

    execute {
        fun copyBundledResource(bundlePath: String, apkPath: String) {
            val loader = Class.forName("app.k00byme.chessassistant.ChessAssistantPatchKt").classLoader
            val input = loader.getResourceAsStream(bundlePath)
                ?: throw IllegalStateException("Chess Assistant resource missing from patch bundle: $bundlePath")
            val output = resourceFile(apkPath, false)
            output.parentFile?.mkdirs()
            input.use { source ->
                output.outputStream().use { target -> source.copyTo(target) }
            }
            require(output.isFile && output.length() > 0L) {
                "Could not add Chess Assistant resource to the APK: $apkPath"
            }
        }

        copyBundledResource("chess-assistant/index.html", "assets/chess-assistant/index.html")
        copyBundledResource("chess-assistant/ChessAssistant.js", "assets/chess-assistant/ChessAssistant.js")
        copyBundledResource(
            "chess-assistant/stockfish-19-lite-single.js",
            "assets/chess-assistant/stockfish-19-lite-single.js"
        )
        copyBundledResource(
            "chess-assistant/stockfish-19-lite-single.wasm",
            "assets/chess-assistant/stockfish-19-lite-single.wasm"
        )
        copyBundledResource("chess-assistant/LICENSE.txt", "assets/chess-assistant/LICENSE.txt")
        copyBundledResource("chess-assistant/ANDROID-ADAPTATION.txt", "assets/chess-assistant/ANDROID-ADAPTATION.txt")

        fun hookActivity(className: String) {
            val fingerprint = Fingerprint(
                definingClass = className,
                name = "onCreate",
                returnType = "V",
                parameters = listOf("Landroid/os/Bundle;"),
                isStatic = false
            )
            val method = fingerprint.methodOrNull ?: throw fingerprint.patchException()
            val implementation = method.implementation
                ?: throw IllegalStateException("onCreate has no DEX implementation: $className")

            val parameterRegisters = method.parameters.sumOf { parameter ->
                if (parameter.type == "J" || parameter.type == "D") 2 else 1
            }
            val activityRegister = implementation.registerCount - parameterRegisters - 1
            require(activityRegister >= 0) {
                "Invalid Activity register for $className.onCreate"
            }

            val installMethod = ImmutableMethodReference(
                EXTENSION_CLASS,
                "install",
                listOf("Landroid/app/Activity;"),
                "V"
            )
            method.addInstruction(
                0,
                BuilderInstruction3rc(
                    Opcode.INVOKE_STATIC_RANGE,
                    activityRegister,
                    1,
                    installMethod
                )
            )
        }

        // Play against bots.
        hookActivity("Lcom/chess/features/versusbots/game/BotGameActivityV2;")

        // Live online games against other players.
        hookActivity("Lcom/chess/realchess/ui/game/RealGameActivity;")

        // Standalone board analysis.
        hookActivity("Lcom/chess/features/analysis/standalonev2/StandaloneAnalysisActivityV2;")
    }
}
