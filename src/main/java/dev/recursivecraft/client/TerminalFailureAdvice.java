package dev.recursivecraft.client;

/** Suggestions follow actual server reason codes; an unknown cause stays unknown. */
final class TerminalFailureAdvice {
    static String key(String reason) {
        if(reason.startsWith("order.recursivecraft.internal_error|"))reason="order.recursivecraft.internal_error";
        return switch(reason) {
            case "order.recursivecraft.recipe_unavailable", "order.recursivecraft.recipe_amounts_changed",
                    "order.recursivecraft.recipe_failed" -> "gui.recursivecraft.failure.recipe";
            case "order.recursivecraft.machine_offline", "order.recursivecraft.machine_changed" -> "gui.recursivecraft.failure.machine";
            case "order.recursivecraft.network_full" -> "gui.recursivecraft.failure.storage";
            case "order.recursivecraft.inputs_changed", "order.recursivecraft.waiting_inputs" -> "gui.recursivecraft.failure.inputs";
            case "order.recursivecraft.internal_error" -> "gui.recursivecraft.failure.internal";
            default -> "gui.recursivecraft.failure.report";
        };
    }
    static boolean stoppedPlanning(boolean searching,boolean craftable,String reason) {
        return !searching && !craftable && !reason.isEmpty();
    }
}
