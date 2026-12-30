package autoanchor;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public class AutoAnchor implements ClientModInitializer {
    // Ticks de espera entre etapas. 1 = rapido. Se der ghost, use 2 ou 3.
    private static final int DELAY = 1;

    private enum Step { PARADO, COLOCAR, CARREGAR, PROTEGER, EXPLODIR }

    private Step step = Step.PARADO;
    private BlockPos pos, escudo;
    private BlockHitResult alvo;
    private Direction face;
    private int espera, tempo;
    private boolean seguro;

    @Override
    public void onInitializeClient() {
        KeyMapping rapida = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autoanchor.fast", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, KeyMapping.Category.MISC));
        KeyMapping tecla = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.autoanchor", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, KeyMapping.Category.MISC));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (rapida.consumeClick()) {
                if (step == Step.PARADO) { seguro = false; iniciar(mc); }
            }
            while (tecla.consumeClick()) {
                if (step == Step.PARADO) { seguro = true; iniciar(mc); }
            }
            if (step != Step.PARADO) tick(mc);
        });
    }

    private void iniciar(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        alvo = hit;
        face = hit.getDirection();
        BlockPos base = hit.getBlockPos();
        pos = mc.level.getBlockState(base).canBeReplaced() ? base : base.relative(face);
        step = Step.COLOCAR;
        espera = 0;
        tempo = 0;
    }

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || ++tempo > 20) {
            step = Step.PARADO;
            return;
        }
        if (espera > 0) {
            espera--;
            return;
        }

        BlockState estado = mc.level.getBlockState(pos);
        switch (step) {
            case COLOCAR -> {
                if (usar(mc, Items.RESPAWN_ANCHOR, alvo)) avancar(Step.CARREGAR);
                else step = Step.PARADO;
            }
            case CARREGAR -> {
                // so carrega se a ancora realmente apareceu
                if (!estado.is(Blocks.RESPAWN_ANCHOR)) return;
                if (usar(mc, Items.GLOWSTONE, naAncora())) avancar(seguro ? Step.PROTEGER : Step.EXPLODIR);
                else step = Step.PARADO;
            }
            case PROTEGER -> {
                // espera a carga entrar antes de por o bloco de protecao
                if (!estado.is(Blocks.RESPAWN_ANCHOR) || estado.getValue(RespawnAnchorBlock.CHARGE) == 0) return;
                double dx = mc.player.getX() - (pos.getX() + 0.5);
                double dz = mc.player.getZ() - (pos.getZ() + 0.5);
                Direction lado = Math.abs(dx) > Math.abs(dz)
                        ? (dx > 0 ? Direction.EAST : Direction.WEST)
                        : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
                escudo = pos.relative(lado);
                if (!mc.level.getBlockState(escudo).canBeReplaced()) {
                    avancar(Step.EXPLODIR); // ja tem bloco na frente
                    return;
                }
                // clica no topo do bloco de baixo, para nao carregar a ancora de novo
                BlockPos chao = escudo.below();
                BlockHitResult noChao = new BlockHitResult(
                        Vec3.atCenterOf(chao).add(0, 0.5, 0), Direction.UP, chao, false);
                if (!mc.level.getBlockState(chao).canBeReplaced() && usar(mc, Items.GLOWSTONE, noChao)) {
                    avancar(Step.EXPLODIR);
                } else {
                    step = Step.PARADO; // sem protecao, nao explode
                }
            }
            case EXPLODIR -> {
                // nao explode se o bloco de protecao nao apareceu
                if (seguro && mc.level.getBlockState(escudo).canBeReplaced()) return;
                // so explode se a carga realmente entrou
                if (!estado.is(Blocks.RESPAWN_ANCHOR) || estado.getValue(RespawnAnchorBlock.CHARGE) == 0) return;
                if (!usar(mc, Items.TOTEM_OF_UNDYING, naAncora())) {
                    usar(mc, Items.RESPAWN_ANCHOR, naAncora());
                }
                step = Step.PARADO;
            }
            default -> step = Step.PARADO;
        }
    }

    private void avancar(Step proximo) {
        step = proximo;
        espera = DELAY - 1;
    }

    private BlockHitResult naAncora() {
        Vec3 ponto = Vec3.atCenterOf(pos).add(
                face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        return new BlockHitResult(ponto, face, pos, false);
    }

    private boolean usar(Minecraft mc, Item item, BlockHitResult hit) {
        for (int slot = 0; slot < 9; slot++) {
            if (!mc.player.getInventory().getItem(slot).is(item)) continue;
            mc.player.getInventory().setSelectedSlot(slot);
            boolean ok = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit).consumesAction();
            if (ok) mc.player.swing(InteractionHand.MAIN_HAND);
            return ok;
        }
        return false;
    }
}
