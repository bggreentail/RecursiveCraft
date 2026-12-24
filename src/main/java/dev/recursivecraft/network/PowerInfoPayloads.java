package dev.recursivecraft.network;

import dev.recursivecraft.runtime.PowerInfoService;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 信息总览 · 电力信息面板的两条包：开/关，以及一次快照。 */
public final class PowerInfoPayloads {
    private PowerInfoPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /** 客户端 → 服务端：面板开着就持续推快照，关掉立刻停流。 */
    public record Toggle(boolean open) implements CustomPacketPayload {
        public static final Type<Toggle> TYPE = new Type<>(id("power_info_toggle"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Toggle> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Toggle::open, Toggle::new);

        public void handle(IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    PowerInfoService.setOpen(player, open());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 一台机器的一行。
     *
     * @param pos      方块坐标（{@code BlockPos.asLong}）
     * @param block    方块 id（客户端自己解析名字与图标，避免每帧翻译）
     * @param kind     0 = 发电，1 = 用电，2 = 未知
     * @param rate     实际生成或工作耗电（FE/t）；未知为 NaN
     * @param reported 机器额定产出（仅参考，FE/t；没有为 NaN）
     * @param stored   当前储能（FE，-1 表示未知）
     * @param capacity 容量（FE，-1 表示未知）
     */
    public record Row(long pos, String block, int kind, double rate, double reported,
                      long stored, long capacity, double output, String source,
                      double input,double prediction,String predictionBasis,String unit,double fePerUnit,String name) {
        public Row(long pos,String block,int kind,double rate,double reported,long stored,long capacity,double output,String source,double input,double prediction,String basis,String unit,double fePerUnit) {
            this(pos,block,kind,rate,reported,stored,capacity,output,source,input,prediction,basis,unit,fePerUnit,"");
        }
        public Row(long pos,String block,int kind,double rate,double reported,long stored,long capacity,double output,String source,double input,double prediction,String basis) {
            this(pos,block,kind,rate,reported,stored,capacity,output,source,input,prediction,basis,"FE",1);
        }
        public double display(double fe){return fe/fePerUnit;}
        public Row(long pos,String block,int kind,double rate,double reported,long stored,long capacity,double output,String source) {
            this(pos,block,kind,rate,reported,stored,capacity,output,source,Double.NaN,Double.NaN,"unknown");
        }
        public Row(long pos,String block,int kind,double rate,double reported,long stored,long capacity) {
            this(pos,block,kind,rate,reported,stored,capacity,Double.NaN,"unsupported");
        }
        // 字段超过 6 个，composite 的重载不够用，手写一个（与 Snapshot 同风格）
        public static final StreamCodec<RegistryFriendlyByteBuf, Row> CODEC = new StreamCodec<>() {
            @Override public Row decode(RegistryFriendlyByteBuf buffer) {
                return new Row(ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(128).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.DOUBLE.decode(buffer),
                        ByteBufCodecs.DOUBLE.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.DOUBLE.decode(buffer),ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.DOUBLE.decode(buffer),ByteBufCodecs.DOUBLE.decode(buffer),ByteBufCodecs.stringUtf8(32).decode(buffer),ByteBufCodecs.stringUtf8(4).decode(buffer),ByteBufCodecs.DOUBLE.decode(buffer),ByteBufCodecs.stringUtf8(192).decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, Row value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.pos());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.block());
                ByteBufCodecs.VAR_INT.encode(buffer, value.kind());
                ByteBufCodecs.DOUBLE.encode(buffer, value.rate());
                ByteBufCodecs.DOUBLE.encode(buffer, value.reported());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.stored());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.capacity());
                ByteBufCodecs.DOUBLE.encode(buffer,value.output());
                ByteBufCodecs.stringUtf8(64).encode(buffer,value.source());
                ByteBufCodecs.DOUBLE.encode(buffer,value.input());
                ByteBufCodecs.DOUBLE.encode(buffer,value.prediction());
                ByteBufCodecs.stringUtf8(32).encode(buffer,value.predictionBasis());
                ByteBufCodecs.stringUtf8(4).encode(buffer,value.unit());
                ByteBufCodecs.DOUBLE.encode(buffer,value.fePerUnit());
                ByteBufCodecs.stringUtf8(192).encode(buffer,value.name());
            }
        };
    }

    /** 服务端 → 客户端：一次快照（行 + 汇总）。 */
    public record Snapshot(int radius, int machines, int generators, int consumers,
                           double generation, double consumption, long stored, long capacity,
                           List<Row> rows, double output, int unknown,double prediction,int predicted) implements CustomPacketPayload {
        public Snapshot(int radius,int machines,int generators,int consumers,double generation,double consumption,long stored,long capacity,List<Row> rows,double output,int unknown) {
            this(radius,machines,generators,consumers,generation,consumption,stored,capacity,rows,output,unknown,Double.NaN,0);
        }
        public Snapshot(int radius,int machines,int generators,int consumers,double generation,double consumption,long stored,long capacity,List<Row> rows) {
            this(radius,machines,generators,consumers,generation,consumption,stored,capacity,rows,0,0);
        }
        public static final Type<Snapshot> TYPE = new Type<>(id("power_info_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = new StreamCodec<>() {
            @Override public Snapshot decode(RegistryFriendlyByteBuf buffer) {
                int radius = ByteBufCodecs.VAR_INT.decode(buffer);
                int machines = ByteBufCodecs.VAR_INT.decode(buffer);
                int generators = ByteBufCodecs.VAR_INT.decode(buffer);
                int consumers = ByteBufCodecs.VAR_INT.decode(buffer);
                double generation = ByteBufCodecs.DOUBLE.decode(buffer);
                double consumption = ByteBufCodecs.DOUBLE.decode(buffer);
                long stored = ByteBufCodecs.VAR_LONG.decode(buffer);
                long capacity = ByteBufCodecs.VAR_LONG.decode(buffer);
                List<Row> rows = ByteBufCodecs.collection(ArrayList::new, Row.CODEC, 4_096).decode(buffer);
                return new Snapshot(radius, machines, generators, consumers,
                        generation, consumption, stored, capacity, rows,ByteBufCodecs.DOUBLE.decode(buffer),ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.DOUBLE.decode(buffer),ByteBufCodecs.VAR_INT.decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, Snapshot value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.radius());
                ByteBufCodecs.VAR_INT.encode(buffer, value.machines());
                ByteBufCodecs.VAR_INT.encode(buffer, value.generators());
                ByteBufCodecs.VAR_INT.encode(buffer, value.consumers());
                ByteBufCodecs.DOUBLE.encode(buffer, value.generation());
                ByteBufCodecs.DOUBLE.encode(buffer, value.consumption());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.stored());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.capacity());
                ByteBufCodecs.collection(ArrayList::new, Row.CODEC, 4_096)
                        .encode(buffer, new ArrayList<>(value.rows()));
                ByteBufCodecs.DOUBLE.encode(buffer,value.output());
                ByteBufCodecs.VAR_INT.encode(buffer,value.unknown());
                ByteBufCodecs.DOUBLE.encode(buffer,value.prediction());
                ByteBufCodecs.VAR_INT.encode(buffer,value.predicted());
            }
        };

        public void handle(IPayloadContext context) {
            context.enqueueWork(() -> dev.recursivecraft.client.PowerInfoPanel.receive(this));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
