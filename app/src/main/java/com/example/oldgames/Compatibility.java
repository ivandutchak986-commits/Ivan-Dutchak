package com.example.oldgames;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Чиста логіка перевірки, без Android-класів. */
final class Compatibility {
    enum Result { OK, NEEDS_ADB, TOO_NEW, WRONG_CPU }

    /** Найменший targetSdk, який система дозволяє встановити звичайним способом. */
    static int minInstallableTarget(int deviceSdk) {
        if (deviceSdk >= 35) return 24;
        if (deviceSdk == 34) return 23;
        return 0;
    }

    static Result check(int deviceSdk, List<String> deviceAbis,
                        int gameMinSdk, int gameTargetSdk, Set<String> gameAbis) {
        if (gameMinSdk > deviceSdk) return Result.TOO_NEW;
        // Гра без нативних бібліотек не залежить від процесора.
        if (!gameAbis.isEmpty() && gameAbis.stream().noneMatch(deviceAbis::contains)) {
            return Result.WRONG_CPU;
        }
        if (gameTargetSdk < minInstallableTarget(deviceSdk)) return Result.NEEDS_ADB;
        return Result.OK;
    }
}
