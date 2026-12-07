package app.k00byme.chessassistant

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val SCREEN_CAPTURE_EXTENSION_CLASS =
    "Lapp/k00byme/chessassistant/extension/ScreenCaptureExtension;"

/**
 * Chess.com 4.10.28 applies FLAG_SECURE from this online-game window policy
 * callback. Clear only that bit immediately after the app applies it.
 *
 * Other window flags, capture permissions, and unrelated activities are left
 * untouched. This patch is deliberately independent of the Stockfish/Assist
 * patch; both can be selected in the same Morphe build.
 */
@Suppress("unused")
val screenCapturePatch = patch(
    name = "Allow screenshots and screen recording",
    description = "Clears Chess.com's FLAG_SECURE on online game windows so screenshots, screen recording and live capture work.",
    default = true
) {
    compatibleWith(Constants.CHESS_COM_COMPATIBILITY)
    extendWith("extensions/extension.mpe")

    execute {
        val fingerprint = Fingerprint(
            definingClass = "Lcom/chess/realchess/ui/game/l;",
            name = "invoke",
            returnType = "Ljava/lang/Object;",
            parameters = listOf(
                "Ljava/lang/Object;",
                "Ljava/lang/Object;"
            ),
            isStatic = false
        )

        val method = fingerprint.methodOrNull ?: throw fingerprint.patchException()
        val implementation = method.implementation
            ?: throw IllegalStateException("Online game window policy callback has no DEX implementation")

        val clearSecureFlag = ImmutableMethodReference(
            SCREEN_CAPTURE_EXTENSION_CLASS,
            "clearSecureFlag",
            listOf("Landroid/view/Window;"),
            "V"
        )

        val callSites = implementation.instructions.mapIndexedNotNull { index, instruction ->
            val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            if ((instruction.opcode == Opcode.INVOKE_VIRTUAL ||
                        instruction.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
                reference != null &&
                reference.definingClass == "Landroid/view/Window;" &&
                reference.name == "addFlags" &&
                reference.returnType == "V" &&
                reference.parameterTypes.map { it.toString() } == listOf("I")
            ) {
                index to instruction
            } else {
                null
            }
        }

        require(callSites.size == 1) {
            "Expected exactly one Window.addFlags(I) call in the online-game FLAG_SECURE policy; found ${callSites.size}"
        }

        callSites.sortedByDescending { it.first }.forEach { (index, instruction) ->
            val hookInstruction = when (instruction) {
                is FiveRegisterInstruction -> {
                    require(instruction.registerCount == 2) {
                        "Unexpected Window.addFlags argument count in online-game policy"
                    }
                    // The first register is the Window receiver. Pass it to the
                    // helper after Chess.com has applied FLAG_SECURE.
                    BuilderInstruction35c(
                        Opcode.INVOKE_STATIC,
                        1,
                        instruction.registerC,
                        0,
                        0,
                        0,
                        0,
                        clearSecureFlag
                    )
                }

                is RegisterRangeInstruction -> {
                    require(instruction.registerCount == 2) {
                        "Unexpected Window.addFlags register range in online-game policy"
                    }
                    BuilderInstruction3rc(
                        Opcode.INVOKE_STATIC_RANGE,
                        instruction.startRegister,
                        1,
                        clearSecureFlag
                    )
                }

                else -> throw IllegalStateException(
                    "Unsupported Window.addFlags instruction format in online-game policy"
                )
            }

            method.addInstruction(index + 1, hookInstruction)
        }
    }
}
