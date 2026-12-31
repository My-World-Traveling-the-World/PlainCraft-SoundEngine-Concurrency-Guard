package local.plaincraft.soundengineguard;

/** Dynamic Surroundings 占用游戏声源的辅助发送槽。语音聊天拥有独立的 OpenAL 上下文。 */
public final class EffectOwner {
    private static volatile long gameReverbContext;

    private EffectOwner() {}

    public static void setGameReverb(long context) {
        gameReverbContext = context;
    }

    public static boolean handlesReverb(long context) {
        return context != 0 && context == gameReverbContext;
    }
}
