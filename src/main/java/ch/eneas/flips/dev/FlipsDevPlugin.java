package ch.eneas.flips.dev;

import ch.eneas.flips.loader.api.FlipsLoader;
import ch.eneas.flips.loader.api.Injectable;
import org.bukkit.plugin.java.JavaPlugin;

@Injectable
public class FlipsDevPlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        FlipsLoader.initPlugin(this);
    }
}
