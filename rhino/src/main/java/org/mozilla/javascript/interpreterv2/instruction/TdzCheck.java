package org.mozilla.javascript.interpreterv2.instruction;

import org.mozilla.javascript.CallFrameV2;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.VarScope;
import org.mozilla.javascript.interpreterv2.InstructionFormatter;

public class TdzCheck extends Instruction {
    private final int index;

    public TdzCheck(int index) {
        this.index = index;
    }

    @Override
    public void interpret(Context cx, CallFrameV2 frame) {
        if (frame.getVar(index) == VarScope.UNINITIALIZED) {
            throw ScriptRuntime.uninitializedBindingError(
                    frame.fnOrScript.getDescriptor().getParamOrVarName(index));
        }
        frame.pc += 1;
    }

    @Override
    public int stackChange() {
        return 0;
    }

    @Override
    public String toDebugString() {
        return InstructionFormatter.formatInstruction(this, "index", index);
    }
}
