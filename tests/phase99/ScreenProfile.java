import com.niteowltv.player.*;
import java.util.*;

class ScreenProfile {
    public static void main(String[] args) {
        long now = 1796587200000L;
        List<Show> day = new ArrayList<>();
        for (int i = 0; i < 48; i++) {
            day.add(new Show(now + i * 1800000L, now + (i + 1) * 1800000L, "Program", "", "", ""));
        }
        List<Fight> cards = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            cards.add(new Fight("id" + i, "Boxer A" + i + " vs Boxer B" + i, "Boxing",
                now + (i + 1) * 3600000L, i % 5 == 0 ? "FINAL" : "UPCOMING",
                "", List.of(), "", false, "", null));
        }
        Profile.bench("guide program lookups", () -> {
            int found = 0;
            for (int i = 0; i < 21000; i++) {
                if (GuideWindow.INSTANCE.program(day, now + (i % 48) * 1800000L) != null) found++;
            }
            return found;
        });
        Profile.bench("cached fight-card filtering", () -> FightData.INSTANCE.visible(cards, now).size());
    }
}
