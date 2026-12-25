package com.truewisWorkshop.titaniumPolitics.headless;

import com.badlogic.gdx.backends.headless.HeadlessApplication;
import com.badlogic.gdx.backends.headless.HeadlessApplicationConfiguration;
import com.titaniumPolitics.game.TestEntryClass;

public class TenDayHeadlessLauncher {
    public static void main(String[] args) {
        HeadlessApplicationConfiguration configuration = new HeadlessApplicationConfiguration();
        configuration.updatesPerSecond = -1;
        new HeadlessApplication(new TestEntryClass(10), configuration);
    }
}
