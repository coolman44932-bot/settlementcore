package claude.settlementcore.test;

import claude.settlementcore.Core;
import claude.settlementcore.Nbt;
import claude.settlementcore.room.DigJob;
import claude.settlementcore.room.PlanPlacement;
import claude.settlementcore.room.Rooms;
import claude.settlementcore.settlement.Building;
import claude.settlementcore.test.MusterSaveGameTests.Fake;
import claude.settlementcore.test.SettlementBlockEntityGameTests.TestSettlement;
import claude.settlementcore.work.Bins;
import claude.settlementcore.work.Chore;
import claude.settlementcore.work.FieldsWork;
import claude.settlementcore.work.OrchardWork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Ground is grass on 26.1 too (found 2026-11-29, Grand Line's scorching steps on grass never fired): {@code #minecraft:dirt} is only dirt,
 * coarse dirt and rooted dirt there; grass, podzol and mycelium are {@code #minecraft:grass_blocks}, moss {@code #minecraft:moss_blocks},
 * and {@code #minecraft:substrate_overworld} is all of them with mud. The orchard asked {@code DIRT} for a bare bed, so on grass (or podzol,
 * or moss) it never planted, never replanted a felled tree, and never asked for saplings. Each test lays the ground players have: grass
 * and dirt side by side, with podzol and moss, and one bed of stone that must stay bare.
 */
@GameTestHolder(Core.MODID)
public class GroundTagsGameTests {

    static final String ORCHARD = "ground_test_orchard", FIELD = "ground_test_field";
    /** The beds' ground, in the stations' order; the last is no earth at all. */
    static final Block[] BEDS = {Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.PODZOL, Blocks.MOSS_BLOCK, Blocks.STONE};
    static final int EARTH = 4;

    /** An orchard of 5 x 4 x 5 on the plot: its beds laid as {@link #BEDS}, the air above them clear, a Sapling Crate holding {@code saplings}. */
    static OrchardWork orchard(GameTestHelper h, TestSettlement t, int saplings) {
        ServerLevel level = h.getLevel();
        Rooms.Room room = UnloadedRoomsGameTests.room(ORCHARD, "Test Grass Orchard", Rooms.Function.ORCHARD, List.of(
                new Rooms.Station("tree", 1, 0, 1, Direction.NORTH), new Rooms.Station("tree", 3, 0, 1, Direction.NORTH),
                new Rooms.Station("tree", 1, 0, 3, Direction.NORTH), new Rooms.Station("tree", 3, 0, 3, Direction.NORTH),
                new Rooms.Station("tree", 2, 0, 2, Direction.NORTH)));
        PlanPlacement pl = PlanPlacement.compute(room, h.absolutePos(new BlockPos(12, 3, 12)), Direction.EAST);
        clear(level, pl.box());
        List<Rooms.Station> st = room.stations();
        for (int i = 0; i < st.size(); i++) {
            level.setBlockAndUpdate(pl.world(new BlockPos(st.get(i).x(), 0, st.get(i).z())), BEDS[i].defaultBlockState());
        }
        BlockPos crate = pl.world(new BlockPos(0, 1, 0));
        barrel(level, crate, OrchardWork.SAPLING_CRATE);
        if (saplings > 0) {
            ((Container) level.getBlockEntity(crate)).setItem(0, new ItemStack(Items.OAK_SAPLING, saplings));
        }
        t.addBuilding(new Building(room.id(), pl.box(), pl.door(), Direction.EAST), false);
        t.works().second(level, 0);
        List<OrchardWork> all = t.works().all(OrchardWork.class);
        h.assertTrue(all.size() == 1 && all.get(0).beds().size() == BEDS.length, "the test's orchard has no work with its " + BEDS.length
                + " beds: the test shows nothing");
        OrchardWork o = all.get(0);
        for (int i = 0; i < BEDS.length; i++) {
            h.assertTrue(level.getBlockState(o.beds().get(i)).is(BEDS[i]), "bed " + i + " is " + level.getBlockState(o.beds().get(i)) + ", not " + BEDS[i]);
        }
        o.rescanSoon();
        return o;
    }

    /** Air through the box, on a stone floor under it. */
    static void clear(ServerLevel level, BoundingBox box) {
        for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY() - 1, box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            level.setBlockAndUpdate(p, p.getY() < box.minY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
    }

    static void barrel(ServerLevel level, BlockPos at, String name) {
        level.setBlockAndUpdate(at, Blocks.BARREL.defaultBlockState());
        CompoundTag tag = new CompoundTag();
        tag.store("CustomName", ComponentSerialization.CODEC, Component.literal(name));
        level.getBlockEntity(at).loadWithComponents(Nbt.input(tag, level.registryAccess()));
    }

    /** What grows on each bed: "sapling", "tree" or "bare". */
    static List<String> grown(ServerLevel level, OrchardWork o) {
        List<String> out = new ArrayList<>();
        for (BlockPos b : o.beds()) {
            BlockState up = level.getBlockState(b.above());
            out.add(up.getBlock() instanceof SaplingBlock ? "sapling" : up.is(BlockTags.LOGS) ? "tree" : up.isAir() ? "bare" : up.toString());
        }
        return out;
    }

    /**
     * A crew's orchard on grass, dirt, podzol and moss, with 5 saplings in the crate: a worker asks for chores and does each at once, and
     * every earth bed gets its sapling (fetched, then planted); the stone bed gets none, and no chore is a sapling for it. Before the fix
     * only the dirt bed was bare earth to the orchard: grass, podzol and moss stayed bare, and the crew had nothing to plant.
     */
    @GameTest(template = "digsite", timeoutTicks = 60, batch = "settlement")
    public static void anOrchardOnGrassPlantsItsSaplings(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestSettlement t = TestSettlement.of(h, new BlockPos(2, 2, 2));
        try {
            OrchardWork o = orchard(h, t, BEDS.length);
            Fake rat = Fake.at(level, t, h.absolutePos(new BlockPos(12, 4, 12)), null);
            rat.setInvulnerable(true);
            rat.hands = true;                                    // it holds the sapling it fetches (the stub's hands are empty otherwise)
            List<String> did = new ArrayList<>();
            for (int i = 0; i < BEDS.length + 1; i++) {
                Chore fetch = o.nextChore(level, rat);
                if (fetch == null || !fetch.what.equals("fetching a sapling")) {
                    did.add(fetch == null ? "nothing" : fetch.what);
                    break;
                }
                Chore plant = fetch.finish(level, rat);
                h.assertTrue(plant != null && plant.what.equals("planting a sapling") && rat.carried().is(Items.OAK_SAPLING),
                        "the fetch gave " + (plant == null ? "no next leg" : plant.what) + " with " + rat.carried() + " in hand");
                h.assertTrue(plant.finish(level, rat) == null, "planting a sapling has a leg after it");
                did.add("planted");
            }
            List<String> got = grown(level, o);
            h.assertTrue(got.subList(0, EARTH).stream().allMatch("sapling"::equals) && got.get(EARTH).equals("bare"),
                    "on grass, dirt, podzol, moss and stone the beds are " + got + " after the crew's chores " + did
                            + ": every earth bed should have its sapling and the stone none");
            h.assertTrue(Bins.count(level, Bins.named(level, t.buildings().get(0).box(), OrchardWork.SAPLING_CRATE), OrchardWork::sapling) == 1,
                    "the crate should keep the one sapling the stone bed could not take");
        } finally {
            t.setRemoved();
        }
        h.succeed();
    }

    /**
     * The orchard away (a night's work) on the same beds: with the crate empty it asks for saplings for its 4 bare beds (not the stone),
     * and with 5 in the crate the night plants all 4 earth beds and keeps the fifth sapling. Before the fix it counted 1 bare bed (the
     * dirt) and planted only that one.
     */
    @GameTest(template = "digsite", timeoutTicks = 60, batch = "settlement")
    public static void anOrchardOnGrassAsksForSaplingsAndPlantsThemAtNight(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestSettlement t = TestSettlement.of(h, new BlockPos(2, 2, 2));
        try {
            OrchardWork o = orchard(h, t, 0);
            List<String> needs = new ArrayList<>(), boosts = new ArrayList<>();
            o.wants(level, needs, boosts);
            h.assertTrue(needs.stream().anyMatch(n -> n.contains("(" + EARTH + " bare beds)")),
                    "with an empty crate the orchard on grass, dirt, podzol and moss asked for " + needs + ", not saplings for " + EARTH + " bare beds");
            BlockPos crate = Bins.named(level, t.buildings().get(0).box(), OrchardWork.SAPLING_CRATE).get(0);
            ((Container) level.getBlockEntity(crate)).setItem(0, new ItemStack(Items.OAK_SAPLING, BEDS.length));
            o.rescanSoon();
            o.nightsWork(level, 1, new ArrayList<>());          // a second away: the beds planted, none fed
            List<String> got = grown(level, o);
            h.assertTrue(got.subList(0, EARTH).stream().allMatch("sapling"::equals) && got.get(EARTH).equals("bare"),
                    "after a night the beds on grass, dirt, podzol, moss and stone are " + got + ": every earth bed should have its sapling and the stone none");
            h.assertTrue(Bins.count(level, List.of(crate), OrchardWork::sapling) == 1, "the crate should keep the one sapling the stone bed could not take");
        } finally {
            t.setRemoved();
        }
        h.succeed();
    }

    /**
     * A field's plot whose farmland went back to earth and grew over with grass (grass spreads onto a dried plot under the sky) is hoed
     * again, as a hoe tills grass. Before the fix only dirt, coarse dirt and rooted dirt were hoed: a plot under grass was lost to the field.
     */
    @GameTest(template = "digsite", timeoutTicks = 40, batch = "settlement")
    public static void aFieldPlotGrownOverWithGrassIsHoedAgain(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestSettlement t = TestSettlement.of(h, new BlockPos(2, 2, 2));
        try {
            Rooms.Room room = UnloadedRoomsGameTests.room(FIELD, "Test Grass Field", Rooms.Function.FIELDS, List.of());
            PlanPlacement pl = PlanPlacement.compute(room, h.absolutePos(new BlockPos(12, 3, 12)), Direction.EAST);
            clear(level, pl.box());
            BlockPos plot = pl.world(new BlockPos(2, 0, 2));
            level.setBlockAndUpdate(plot, Blocks.FARMLAND.defaultBlockState());
            t.addBuilding(new Building(room.id(), pl.box(), pl.door(), Direction.EAST), false);
            t.works().second(level, 0);
            List<FieldsWork> all = t.works().all(FieldsWork.class);
            h.assertTrue(all.size() == 1, "the test's field has no work: the test shows nothing");
            FieldsWork f = all.get(0);
            f.rescanSoon();
            Fake rat = Fake.at(level, t, plot.above(), null);
            rat.setInvulnerable(true);
            Chore first = f.nextChore(level, rat);              // the plot found as farmland (nothing to sow: no seeds)
            level.setBlockAndUpdate(plot, Blocks.GRASS_BLOCK.defaultBlockState());
            Chore hoe = f.nextChore(level, rat);
            h.assertTrue(hoe != null && hoe.what.equals("hoeing"), "a plot grown over with grass gave the chore "
                    + (hoe == null ? "none" : hoe.what) + " (before it: " + (first == null ? "none" : first.what) + "), not hoeing");
            hoe.finish(level, rat);
            h.assertTrue(level.getBlockState(plot).is(Blocks.FARMLAND), "the hoed plot is " + level.getBlockState(plot) + ", not farmland");
        } finally {
            t.setRemoved();
        }
        h.succeed();
    }

    /** What the dig counts as the ground itself takes in the grass, moss and mud that left {@code #minecraft:dirt}. */
    @GameTest(template = "digsite", timeoutTicks = 20, batch = "settlement")
    public static void theDigCountsGrassMossAndMudAsGround(GameTestHelper h) {
        for (Block b : new Block[]{Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM,
                Blocks.MOSS_BLOCK, Blocks.PALE_MOSS_BLOCK, Blocks.MUD, Blocks.MUDDY_MANGROVE_ROOTS}) {
            h.assertTrue(DigJob.natural(b.defaultBlockState()), b + " is not ground to the dig");
        }
        h.succeed();
    }
}
