package dev.recursivecraft.client;

import java.util.LinkedHashSet;
import java.util.List;

/** Client draft only; changing this selection never sends a binding packet. */
final class MachineMappingSelection<T> {
    private final List<T> options;
    private final LinkedHashSet<T> selected = new LinkedHashSet<>();
    private int scroll;
    private int visibleRows = 1;

    MachineMappingSelection(List<T> options) { this.options = List.copyOf(options); selectAll(); }
    List<T> selected() { return List.copyOf(selected); }
    boolean isSelected(T option) { return selected.contains(option); }
    void toggle(T option) { if (options.contains(option) && !selected.remove(option)) selected.add(option); }
    void selectAll() { selected.addAll(options); }
    void clear() { selected.clear(); }
    boolean canConfirm() { return !selected.isEmpty(); }
    boolean allSelected() { return selected.containsAll(options); }
    int count() { return options.size(); }
    int scroll() { return scroll; }
    int maxScroll() { return Math.max(0, count() - visibleRows); }
    void fitRows(int rows) { visibleRows = Math.max(1, rows); scroll = Math.clamp(scroll, 0, maxScroll()); }
    void scrollBy(double delta) { scroll = Math.clamp(scroll - (int) Math.signum(delta), 0, maxScroll()); }
    void scrollTo(double fraction) { scroll = (int) Math.round(Math.clamp(fraction, 0.0, 1.0) * maxScroll()); }
    T visibleOption(int row) {
        return row < 0 || row >= visibleRows || scroll + row >= count() ? null : options.get(scroll + row);
    }
}
