package dev.recursivecraft.runtime;

/**
 * 原版经验「等级 ↔ 点数」换算。
 *
 * <p>原版把「升到第 L 级所需累计点数」按三段抛物线定义；本类把它与反函数集中到一处，
 * 避免服务端维护经验（{@code NetworkLinkerUpgradeService}）、玩家当前点数
 * （{@code ExperienceFluidCompat}）与客户端显示「可取出等级」各写一份、算出不同结果。
 *
 * <p>所有返回都按 {@code int} 饱和，因为原版 {@code Player#giveExperiencePoints} 只吃 int。
 */
public final class ExperienceMath {
    /** 累计点数超出 int 之后公式失去意义，这是能精确表示的最高等级。 */
    public static final int MAX_LEVEL = 20_000;
    /** 等级 0~16 的下界，超过它换第二段公式。 */
    private static final int FIRST_BAND = 16;
    private static final int SECOND_BAND = 31;

    private ExperienceMath() {
    }

    /**
     * 升到 {@code level} 级所需的累计经验点数。
     *
     * <p>刻意**不**按 {@link #MAX_LEVEL} 截断：这里有玩家真实等级入参（原版等级可以超过
     * 存储上限），截断会让「玩家当前点数」算少，所以只按 {@code int} 饱和。
     */
    public static int pointsForLevel(int level) {
        int clamped = Math.max(0, level);
        double value;
        if (clamped <= FIRST_BAND) value = (double) clamped * clamped + 6D * clamped;
        else if (clamped <= SECOND_BAND) value = 2.5D * clamped * clamped - 40.5D * clamped + 360D;
        else value = 4.5D * clamped * clamped - 162.5D * clamped + 2220D;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, Math.round(value)));
    }

    /**
     * 这些经验点数最多能换到第几级（向下取整）。
     *
     * <p>第三段公式是二次的，可直接解出候选根，再用 {@link #pointsForLevel} 精确回代校正 ±1，
     * 因此不依赖任何浮点误差假设。结果按 {@link #MAX_LEVEL} 封顶——再往上维护等级本身也会被
     * 服务端夹住，显示更高的数字只会与实际可设置的值不一致。
     */
    public static int levelForPoints(long points) {
        if (points <= 0) return 0;
        if (points >= pointsForLevel(MAX_LEVEL)) return MAX_LEVEL;
        int guess;
        if (points < pointsForLevel(FIRST_BAND + 1)) {
            // L² + 6L - P <= 0
            guess = (int) Math.floor(-3D + Math.sqrt(9D + points));
        } else if (points < pointsForLevel(SECOND_BAND + 1)) {
            // 2.5L² - 40.5L + 360 - P <= 0
            guess = (int) Math.floor((40.5D + Math.sqrt(40.5D * 40.5D - 10D * (360D - points))) / 5D);
        } else {
            // 4.5L² - 162.5L + 2220 - P <= 0
            guess = (int) Math.floor(
                    (162.5D + Math.sqrt(162.5D * 162.5D - 18D * (2220D - points))) / 9D);
        }
        guess = Math.max(0, Math.min(MAX_LEVEL, guess));
        while (guess > 0 && pointsForLevel(guess) > points) guess--;
        while (guess < MAX_LEVEL && pointsForLevel(guess + 1) <= points) guess++;
        return guess;
    }
}
