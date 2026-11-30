package crosis47.minecraft.custommcmmoanvils;

import io.netty.channel.Channel;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;

/** Paper 26.3 packet adapters. All reflected members are resolved before Java pack delivery starts. */
final class JavaAnvilPackets {
    private static final String GAME = "net.minecraft.network.protocol.game.";
    private final Class<?> state = type("net.minecraft.world.level.block.state.BlockState");
    private final Class<?> pos = type("net.minecraft.core.BlockPos");
    private final Class<?> section = type("net.minecraft.core.SectionPos");
    private final Class<?> entityType = type("net.minecraft.world.entity.EntityType");
    private final Class<?> vec = type("net.minecraft.world.phys.Vec3");
    private final Class<?> chunkData = type(GAME + "ClientboundLevelChunkPacketData");
    private final Class<?> lightData = type(GAME + "ClientboundLightUpdatePacketData");
    private final Class<?> blockParticleOption = type("net.minecraft.core.particles.BlockParticleOption");
    private final Class<?> particleType = type("net.minecraft.core.particles.ParticleType");
    private final Class<?> shortSet = type("it.unimi.dsi.fastutil.shorts.ShortSet");
    private final Class<?> spawnInfo = type(GAME + "CommonPlayerSpawnInfo");
    private final Class<?> resourceKey = type("net.minecraft.resources.ResourceKey");
    private final Class<?> block = type("net.minecraft.world.level.block.Block");
    private final Class<?> craftPlayer = type("org.bukkit.craftbukkit.entity.CraftPlayer");
    private final Method playerHandle = method(craftPlayer, "getHandle");
    private final Field playerListener = field(type("net.minecraft.server.level.ServerPlayer"), "connection");
    private final Field listenerConnection = field(type("net.minecraft.server.network.ServerCommonPacketListenerImpl"), "connection");
    private final Field connectionChannel = field(type("net.minecraft.network.Connection"), "channel");
    private final Method nativeState = method(type("org.bukkit.craftbukkit.block.data.CraftBlockData"), "getState");
    private final Method id = method(block, "getId", state);
    private final Method stateById = method(block, "stateById", int.class);
    private final Method[] blockAxes = axes(pos, "getX", "getY", "getZ");
    private final Method[] sectionAxes = axes(section, "x", "y", "z");
    private final Method dimension = method(spawnInfo, "dimension");
    private final Method identifier = method(resourceKey, "identifier");
    private final Object fallingBlock = get(field(type("net.minecraft.world.entity.EntityTypes"), "FALLING_BLOCK"), null);

    private final PacketShape chunk = game("LevelChunkWithLight", int.class, int.class, chunkData, lightData);
    private final Field chunkBuffer = field(chunkData, "buffer");
    private final Field heightmaps = field(chunkData, "heightmaps");
    private final Field chunkEntities = field(chunkData, "blockEntitiesData");
    private final Constructor<?> newChunkData = constructor(chunkData, Map.class, byte[].class, List.class);

    private final PacketShape update = game("BlockUpdate", pos, state);
    private final PacketShape multi = game("SectionBlocksUpdate", section, shortSet, state.arrayType());
    private final Field multiPosition = field(multi.type(), "sectionPos");
    private final Field multiPositions = field(multi.type(), "positions");
    private final Field multiStates = field(multi.type(), "states");
    private final Constructor<?> orderedShortSet =
            constructor(type("it.unimi.dsi.fastutil.shorts.ShortLinkedOpenHashSet"), short[].class);
    private final PacketShape bundle = game("Bundle", Iterable.class);
    private final PacketShape levelEvent = game("LevelEvent", int.class, pos, int.class, boolean.class);
    private final PacketShape addEntity = game("AddEntity", int.class, UUID.class, double.class, double.class,
            double.class, float.class, float.class, entityType, int.class, vec, double.class);
    private final PacketShape particles = gameRecord("LevelParticles");
    private final Constructor<?> newBlockParticles = constructor(blockParticleOption, particleType, state);
    private final Method particleState = method(blockParticleOption, "getState");
    private final Method particleKind = method(blockParticleOption, "getType");
    private final Method subPackets = method(bundle.type(), "subPackets");

    private final Class<?> login = type(GAME + "ClientboundLoginPacket");
    private final Class<?> respawn = type(GAME + "ClientboundRespawnPacket");
    private final Method loginSpawn = method(login, "commonPlayerSpawnInfo");
    private final Method respawnSpawn = method(respawn, "commonPlayerSpawnInfo");

    private final JavaAnvilStates states = new JavaAnvilStates(ids("anvil"), ids("chipped_anvil"), ids("damaged_anvil"));

    Channel channel(Player player) {
        var listener = get(playerListener, call(playerHandle, player));
        return (Channel) get(connectionChannel, get(listenerConnection, listener));
    }

    NamespacedKey newWorld(Object packet) {
        Method spawn = packet.getClass() == login ? loginSpawn : packet.getClass() == respawn ? respawnSpawn : null;
        if (spawn == null) return null;
        return NamespacedKey.fromString(call(identifier, call(dimension, call(spawn, packet))).toString());
    }

    Object rewrite(Object packet, JavaAnvilVisuals.WorldIndex world, boolean custom) {
        var kind = packet.getClass();
        if (kind == chunk.type()) return chunk(packet, world, custom);
        if (kind == update.type()) {
            var position = update.value(packet, "getPos");
            var original = update.value(packet, "getBlockState");
            int from = id(original);
            int to = states.render(from, station(world, custom && states.isUndamaged(from), position));
            return from == to ? packet : update.newPacket(position, call(stateById, null, to));
        }
        if (kind == multi.type()) return section(packet, world, custom);
        if (kind == bundle.type()) {
            var parts = (Iterable<?>) call(subPackets, packet);
            List<Object> changed = null;
            int index = 0;
            for (var part : parts) {
                var replacement = rewrite(part, world, custom);
                if (changed == null && replacement != part) {
                    changed = new ArrayList<>();
                    var prior = parts.iterator();
                    for (int i = 0; i < index; i++) changed.add(prior.next());
                }
                if (changed != null) changed.add(replacement);
                index++;
            }
            return changed == null ? packet : bundle.newPacket(changed);
        }
        if (kind == levelEvent.type()) {
            int event = levelEvent.number(packet, "getType");
            // These vanilla level events carry a block state ID in the data field.
            if (event == 2001 || event == 2008 || event == 2014) {
                var position = levelEvent.value(packet, "getPos");
                int from = levelEvent.number(packet, "getData");
                int to = states.render(from, station(world, custom && states.isUndamaged(from), position));
                if (from != to) return levelEvent.newPacket(event, position, to, levelEvent.value(packet, "isGlobalEvent"));
            }
        }
        if (kind == addEntity.type() && addEntity.value(packet, "getType") == fallingBlock) {
            int from = addEntity.number(packet, "getData");
            int to = states.ordinary(from);
            if (from != to) {
                var args = addEntity.values(packet, "getId", "getUUID", "getX", "getY", "getZ", "getXRot",
                        "getYRot", "getType", "getData", "getMovement", "getYHeadRot");
                args[8] = to;
                args[10] = ((Number) args[10]).doubleValue();
                return addEntity.newPacket(args);
            }
        }
        if (kind == particles.type()) return particles(packet, world, custom);
        return packet;
    }

    private Object chunk(Object packet, JavaAnvilVisuals.WorldIndex world, boolean custom) {
        var data = chunk.value(packet, "chunkData");
        byte[] from = (byte[]) get(chunkBuffer, data);
        int x = chunk.number(packet, "x");
        int z = chunk.number(packet, "z");
        var placed = custom ? world.chunk(x, z) : Map.<Integer, Map<Integer, AnvilType>>of();
        var to = JavaAnvilChunkSections.rewrite(from, world.firstSection(), placed, states);
        if (from == to) return packet;
        var replacement = create(newChunkData, get(heightmaps, data), to, get(chunkEntities, data));
        return chunk.newPacket(x, z, replacement, chunk.value(packet, "lightData"));
    }

    private Object section(Object packet, JavaAnvilVisuals.WorldIndex world, boolean custom) {
        var origin = get(multiPosition, packet);
        int x = coordinate(sectionAxes, origin, 0);
        int y = coordinate(sectionAxes, origin, 1);
        int z = coordinate(sectionAxes, origin, 2);
        var placed = custom ? world.chunk(x, z).get(y) : null;
        var positions = (short[]) get(multiPositions, packet);
        var originals = (Object[]) get(multiStates, packet);
        Object[] changed = null;
        for (int i = 0; i < originals.length; i++) {
            int from = id(originals[i]);
            int packed = positions[i];
            // A section update stores X/Z/Y, while the chunk palette stores Y/Z/X.
            int index = JavaAnvilChunkSections.index(packed >> 8, packed, packed >> 4);
            int to = states.render(from, placed != null && states.isUndamaged(from) ? placed.get(index) : null);
            if (from != to) {
                if (changed == null) changed = originals.clone();
                changed[i] = call(stateById, null, to);
            }
        }
        return changed == null ? packet : multi.newPacket(origin, create(orderedShortSet, positions), changed);
    }

    private Object particles(Object packet, JavaAnvilVisuals.WorldIndex world, boolean custom) {
        var particle = particles.value(packet, "particle");
        if (!blockParticleOption.isInstance(particle)) return packet;
        int from = id(call(particleState, particle));
        int x = (int) Math.floor((double) particles.value(packet, "x"));
        int y = (int) Math.floor((double) particles.value(packet, "y"));
        int z = (int) Math.floor((double) particles.value(packet, "z"));
        int to = states.render(from, custom && states.isUndamaged(from) ? world.station(x, y, z) : null);
        if (from == to) return packet;
        var args = particles.values(packet, "particle", "overrideLimiter", "alwaysShow", "x", "y", "z", "xDist", "yDist",
                "zDist", "xMaxSpeed", "yMaxSpeed", "zMaxSpeed", "count", "randomizationType");
        args[0] = create(newBlockParticles, call(particleKind, particle), call(stateById, null, to));
        return particles.newPacket(args);
    }

    private AnvilType station(JavaAnvilVisuals.WorldIndex world, boolean custom, Object position) {
        return custom ? world.station(coordinate(blockAxes, position, 0), coordinate(blockAxes, position, 1),
                coordinate(blockAxes, position, 2)) : null;
    }

    private int[] ids(String material) {
        var result = new int[4];
        var directions = List.of("north", "east", "south", "west");
        for (int i = 0; i < result.length; i++) {
            var data = Bukkit.createBlockData("minecraft:" + material + "[facing=" + directions.get(i) + "]");
            result[i] = id(call(nativeState, data));
        }
        return result;
    }

    private int id(Object blockState) {
        return (int) call(id, null, blockState);
    }

    private static Method[] axes(Class<?> type, String x, String y, String z) {
        return new Method[] {method(type, x), method(type, y), method(type, z)};
    }

    private static int coordinate(Method[] axes, Object value, int axis) {
        return (int) call(axes[axis], value);
    }

    private static PacketShape game(String name, Class<?>... parameters) {
        var packet = type(GAME + "Clientbound" + name + "Packet");
        return new PacketShape(packet, constructor(packet, parameters));
    }

    private static PacketShape gameRecord(String name) {
        var packet = type(GAME + "Clientbound" + name + "Packet");
        var types = Arrays.stream(packet.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getType).toArray(Class<?>[]::new);
        return new PacketShape(packet, constructor(packet, types));
    }

    private static final class PacketShape {
        private final Class<?> type;
        private final Constructor<?> constructor;
        private final Map<String, Method> accessors = new HashMap<>();

        PacketShape(Class<?> type, Constructor<?> constructor) {
            this.type = type;
            this.constructor = constructor;
            for (var method : type.getMethods()) {
                if (method.getParameterCount() == 0) accessors.put(method.getName(), method);
            }
        }

        Class<?> type() {
            return type;
        }

        Object value(Object packet, String method) {
            return call(accessors.get(method), packet);
        }

        int number(Object packet, String method) {
            return (int) value(packet, method);
        }

        Object[] values(Object packet, String... methods) {
            var result = new Object[methods.length];
            for (int i = 0; i < methods.length; i++) result[i] = value(packet, methods[i]);
            return result;
        }

        Object newPacket(Object... values) {
            return create(constructor, values);
        }
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name, false, JavaAnvilPackets.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Missing Paper 26.3 class " + name, e);
        }
    }

    private static Field field(Class<?> owner, String name) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(owner.getName() + "." + name, e);
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            return owner.getMethod(name, parameters);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(owner.getName() + "." + name, e);
        }
    }

    private static Constructor<?> constructor(Class<?> owner, Class<?>... parameters) {
        try {
            var constructor = owner.getDeclaredConstructor(parameters);
            constructor.setAccessible(true);
            return constructor;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(owner.getName() + " constructor", e);
        }
    }

    private static Object get(Field field, Object receiver) {
        try {
            return field.get(receiver);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(field.toString(), e);
        }
    }

    private static Object call(Method method, Object receiver, Object... parameters) {
        try {
            return method.invoke(receiver, parameters);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(method.toString(), e);
        }
    }

    private static Object create(Constructor<?> constructor, Object... parameters) {
        try {
            return constructor.newInstance(parameters);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(constructor.toString(), e);
        }
    }
}
