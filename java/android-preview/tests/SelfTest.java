package ai.openidea.android.preview;

import com.android.ide.common.rendering.api.ResourceNamespace;
import com.android.ide.common.rendering.api.ResourceReference;
import com.android.resources.ResourceType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

// Run with java -ea -cp 'openidea-android-preview.jar:<engine-dir>/*' tests/SelfTest.java.
public final class SelfTest {
    public static void main(String[] args) throws Exception {
        linkedAndSynthesizedResources();
        dynamicIdCollisions();
    }

    private static void linkedAndSynthesizedResources() throws Exception {
        RClassRegistry registry = new RClassRegistry();
        Path aar = Files.createTempDirectory("legacy-aar");
        try {
            Files.writeString(aar.resolve("AndroidManifest.xml"), "<manifest package=\"legacy.lib\" />");
            Files.writeString(aar.resolve("R.txt"), """
                    int drawable legacy_icon 0x7f020021
                    int string shared 0x00000000
                    int attr tint 0x7f010001
                    int attr text_color 0
                    int[] styleable Badge { 0x010100d4, 0x7f010001, 0 }
                    int styleable Badge_android_background 0
                    int styleable Badge_tint 1
                    int styleable Badge_text_color 2
                    """);
            registry.indexExplodedAars(List.of(aar.resolve("res")));
        } finally {
            Files.deleteIfExists(aar.resolve("R.txt"));
            Files.deleteIfExists(aar.resolve("AndroidManifest.xml"));
            Files.delete(aar);
        }

        ResourceReference animator = ref(ResourceType.ANIMATOR, "btn_press");
        ResourceReference shared = ref(ResourceType.STRING, "shared");
        ResourceReference tint = ref(ResourceType.ATTR, "tint");
        registry.registerMapping(0x7f020021, animator);
        registry.registerMapping(0x7f030001, shared);
        registry.registerMapping(0x7f040005, tint);
        checkMapping(registry, animator, 0x7f020021);
        checkMapping(registry, shared, 0x7f030001);
        checkMapping(registry, tint, 0x7f040005);

        try (ProjectClassLoader loader = ProjectClassLoader.create(List.of(), registry, SelfTest.class.getClassLoader())) {
            int icon = loader.loadClass("legacy.lib.R$drawable").getField("legacy_icon").getInt(null);
            assert icon != 0 && icon != 0x7f020021;
            checkMapping(registry, ref(ResourceType.DRAWABLE, "legacy_icon"), icon);
            assert loader.loadClass("legacy.lib.R$string").getField("shared").getInt(null) == 0x7f030001;
            Class<?> styleable = loader.loadClass("legacy.lib.R$styleable");
            int[] badge = (int[]) styleable.getField("Badge").get(null);
            assert badge[0] == 0x010100d4;
            assert badge[styleable.getField("Badge_tint").getInt(null)] == 0x7f040005;
            Class<?> attrs = loader.loadClass("legacy.lib.R$attr");
            assert attrs.getField("tint").getInt(null) == 0x7f040005;
            assert attrs.getField("text_color").getInt(null) == badge[2];
            checkMapping(registry, ref(ResourceType.ATTR, "text_color"), badge[2]);
        }
    }

    private static void dynamicIdCollisions() {
        RClassRegistry registry = new RClassRegistry();
        ResourceReference dynamic = ref(ResourceType.ID, "new_view");
        int generated = registry.getOrGenerateResourceId(dynamic);
        assert generated != 0 && (generated >>> 24) != 0x7f;
        checkMapping(registry, dynamic, generated);
        ResourceReference reserved = ref(ResourceType.STRING, "reserved");
        registry.registerMapping(generated + 1, reserved);
        ResourceReference other = ref(ResourceType.ID, "other");
        int otherId = registry.getOrGenerateResourceId(other);
        checkMapping(registry, reserved, generated + 1);
        checkMapping(registry, other, otherId);

        registry.registerMapping(0x7f050001, dynamic);
        checkMapping(registry, dynamic, 0x7f050001);
        assert registry.resolveResourceId(generated) == null;
        ResourceReference linked = ref(ResourceType.ANIMATOR, "linked");
        registry.registerMapping(otherId, linked);
        checkMapping(registry, linked, otherId);
        int reassigned = registry.getOrGenerateResourceId(other);
        assert reassigned != otherId;
        checkMapping(registry, other, reassigned);
    }

    private static ResourceReference ref(ResourceType type, String name) {
        return new ResourceReference(ResourceNamespace.RES_AUTO, type, name);
    }

    private static void checkMapping(RClassRegistry registry, ResourceReference ref, int id) {
        assert registry.getOrGenerateResourceId(ref) == id : ref;
        assert ref.equals(registry.resolveResourceId(id)) : registry.resolveResourceId(id);
    }
}
