package org.mozilla.javascript.interpreterv2.instruction;

import org.mozilla.javascript.CallFrameV2;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.interpreterv2.InstructionFormatter;

public class DefLet extends Instruction {
    private final String varName;

    public DefLet(String varName) {
        this.varName = varName;
    }

    @Override
    public void interpret(Context cx, CallFrameV2 frame) {
        frame.scope.createMutableBinding(varName, false);
        frame.pc += 1;
    }

    @Override
    public int stackChange() {
        return 0;
    }

    @Override
    public String toDebugString() {
        return InstructionFormatter.formatInstruction(this, "varName", varName);
    }
}
