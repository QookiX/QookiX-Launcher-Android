package net.kdt.pojavlaunch.customcontrols;

import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 同一个控件组内单个控件的上下图层顺序（`zOrder`，数值越大越靠上）。
 */
public final class ControlZOrderHelper {
    private ControlZOrderHelper() {}

    /** 按 `zOrder` 升序对一组控件调用 `bringToFront()`（相同值保持原顺序）。 */
    public static void bringGroupOrdered(List<ControlInterface> all, String groupId) {
        List<ControlInterface> members = new ArrayList<>();
        for (ControlInterface b : all) {
            if (b == null || b.getProperties() == null) continue;
            if (groupId == null) {
                if (b.getProperties().groupId == null || b.getProperties().groupId.isEmpty()) members.add(b);
            } else if (groupId.equals(b.getProperties().groupId)) {
                members.add(b);
            }
        }
        members.sort(Comparator.comparingInt(b -> b.getProperties().zOrder));
        for (ControlInterface b : members) {
            b.getControlView().bringToFront();
        }
    }

    /**
     * 调整目标控件在同组内的图层顺序。
     *
     * @param mode 0=上移一层，1=下移一层，2=置于顶层，3=置于底层
     */
    public static void adjust(ControlLayout layout, ControlInterface target, int mode) {
        if (layout == null || target == null || target.getProperties() == null) return;
        String gid = target.getProperties().groupId;
        List<ControlInterface> peers = new ArrayList<>();
        for (ControlInterface b : layout.getButtonChildren()) {
            if (b == null || b.getProperties() == null) continue;
            String bg = b.getProperties().groupId;
            boolean same = (gid == null || gid.isEmpty()) ? (bg == null || bg.isEmpty()) : gid.equals(bg);
            if (same) peers.add(b);
        }
        if (peers.size() <= 1) return;
        peers.sort(Comparator.comparingInt(b -> b.getProperties().zOrder));
        int idx = peers.indexOf(target);
        if (idx < 0) return;
        int next = idx;
        if (mode == 0) next = Math.min(peers.size() - 1, idx + 1);
        else if (mode == 1) next = Math.max(0, idx - 1);
        else if (mode == 2) next = peers.size() - 1;
        else if (mode == 3) next = 0;
        if (next == idx) return;
        peers.remove(idx);
        peers.add(next, target);
        for (int i = 0; i < peers.size(); i++) {
            peers.get(i).getProperties().zOrder = i;
        }
        layout.applyLayerZOrder();
        layout.setModified(true);
    }
}
