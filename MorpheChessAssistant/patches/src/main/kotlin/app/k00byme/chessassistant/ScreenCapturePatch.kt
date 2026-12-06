package app.k00byme.chessassistant

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val SCREEN_CAPTURE_HELPER =
    "Lapp/k00byme/chessassistant/extension/ScreenCaptureCompat;"

@Suppress("unused")
val chessScreenCapturePatch = patch(
    name = "Allow screenshots and screen recording in live games",
    description = "Clears Android FLAG_SECURE only in Chess.com's live online game activity so gameplay can be captured."
) {
    compatibleWith(Constants.CHESS_COM_COMPATIBILITY)
    extendWith("extensions/extension.mpe")

    execute {
        val clearSecureFlag = ImmutableMethodReference(
            SCREEN_CAPTURE_HELPER,
            "clearSecureFlag",
            listOf("Landroid/app/Activity;"),
            "V"
        )

        fun hookLifecycleCallback(
            methodName: String,
            parameters: List<String>,
            required: Boolean
        ) {
            val fingerprint = Fingerprint(
                definingClass = "Lcom/chess/realchess/ui/game/RealGameActivity;",
                name = methodName,
                returnType = "V",
                parameters = parameters,
                isStatic = false
            )
            val method = fingerprint.methodOrNull
            if (method == null) {
                if (required) throw fingerprint.patchException()
                return
            }

            val implementation = method.implementation
            if (implementation == null) {
                if (required) {
                    throw IllegalStateException(
                        "RealGameActivity->$methodName has no DEX implementation"
                    )
                }
                return
            }

            val parameterRegisters = method.parameters.sumOf { parameter ->
                if (parameter.type == "J" || parameter.type == "D") 2 else 1
            }
            val activityRegister =
                implementation.registerCount - parameterRegisters - 1

            require(activityRegister >= 0) {
                "Invalid Activity register in RealGameActivity->$methodName"
            }

            val returnSites = implementation.instructions.mapIndexedNotNull { index, instruction ->
                if (instruction.opcode == Opcode.RETURN_VOID) index else null
            }

            if (returnSites.isEmpty()) {
                if (required) {
                    throw IllegalStateException(
                        "RealGameActivity->$methodName has no return-void instruction"
                    )
                }
                return
            }

            // Insert immediately before every return so the original lifecycle
            // callback runs first and cannot re-enable FLAG_SECURE afterward.
            returnSites.sortedDescending().forEach { index ->
                val hookInstruction = if (activityRegister <= 15) {
                    BuilderInstruction35c(
                        Opcode.INVOKE_STATIC,
                        1,
                        activityRegister,
                        0,
                        0,
                        0,
                        0,
                        clearSecureFlag
                    )
                } else {
                    BuilderInstruction3rc(
                        Opcode.INVOKE_STATIC_RANGE,
                        activityRegister,
                        1,
                        clearSecureFlag
                    )
                }
                method.addInstruction(index, hookInstruction)
            }
        }

        // Required anchor: the online-game Activity must be present in the target APK.
        hookLifecycleCallback(
            "onCreate",
            listOf("Landroid/os/Bundle;"),
            required = true
        )

        // Re-apply after lifecycle callbacks that may set the secure window flag.
        hookLifecycleCallback("onResume", emptyList(), required = false)
        hookLifecycleCallback(
            "onWindowFocusChanged",
            listOf("Z"),
            required = false
        )
    }
}
