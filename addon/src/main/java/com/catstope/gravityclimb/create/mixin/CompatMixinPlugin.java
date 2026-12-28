package com.catstope.gravityclimb.create.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Плагин для миксинов совместимости: миксин в классы другого мода применяется, только если этот мод установлен.
 * Имя мода берётся из пакета миксина: create.mixin.create.* -> мод "create".
 */
public final class CompatMixinPlugin implements IMixinConfigPlugin {
    private static final String PREFIX = "com.catstope.gravityclimb.create.mixin.";

    /**
     * Ничего не нужно при загрузке.
     */
    @Override
    public void onLoad(String mixinPackage) {}

    /**
     * Своя таблица имён не нужна (NeoForge 1.21.1 работает на именах Mojang).
     */
    @Override
    public String getRefMapperConfig() {
        return null;
    }

    /**
     * Применять миксин, только если мод из имени его пакета загружается.
     */
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(PREFIX)) {
            return true;
        }
        String rest = mixinClassName.substring(PREFIX.length());
        int dot = rest.indexOf('.');
        if (dot < 0) {
            return true;
        }
        String modId = rest.substring(0, dot);
        LoadingModList list = LoadingModList.get();
        return list != null && list.getModFileById(modId) != null;
    }

    /**
     * Не используется.
     */
    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    /**
     * Дополнительных миксинов нет.
     */
    @Override
    public List<String> getMixins() {
        return null;
    }

    /**
     * Не используется.
     */
    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    /**
     * Не используется.
     */
    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
