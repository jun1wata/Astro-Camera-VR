package com.jun1wata.astrocameravr;

import java.util.function.BooleanSupplier;

final class TrafficRestart {
    enum Result { CANCELED, STOP_FAILED, WRITE_FAILED, BEGIN_FAILED, WAITING_FRAME }

    static Result run(BooleanSupplier allowed, BooleanSupplier stop,
                      BooleanSupplier write, BooleanSupplier begin) {
        if (!allowed.getAsBoolean()) return Result.CANCELED;
        if (!stop.getAsBoolean()) return Result.STOP_FAILED;
        if (!allowed.getAsBoolean()) return Result.CANCELED;
        if (!write.getAsBoolean()) return Result.WRITE_FAILED;
        if (!allowed.getAsBoolean()) return Result.CANCELED;
        if (!begin.getAsBoolean()) return Result.BEGIN_FAILED;
        return allowed.getAsBoolean() ? Result.WAITING_FRAME : Result.CANCELED;
    }

    private TrafficRestart() {}
}
