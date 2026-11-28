package com.ancientkira.mca.client.render.layer;

import com.ancientkira.mca.MCA;
import com.ancientkira.mca.client.render.HumanoidModelPose;
import com.ancientkira.mca.client.render.VillagerStateHolder;
import com.ancientkira.mca.client.render.VillagerVisuals;
import com.ancientkira.mca.client.resources.ColorPalette;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

public class SkinLayer<S extends HumanoidRenderState, M extends HumanoidModel<S>> extends VillagerLayer<S, M> {
    public SkinLayer(RenderLayerParent<S, M> renderer, M model) {
        super(renderer, model);
    }

    @Override
    protected void prepareModel(S state) {
        if (getParentModel() instanceof com.ancientkira.mca.client.model.VillagerEntityBaseModelMCA villagerModel
                && state instanceof com.ancientkira.mca.client.render.VillagerRenderState villagerState) {
            villagerModel.applyPanicPose(villagerState);
            villagerModel.applyBabySitting(villagerState);
        }
        if (getParentModel() instanceof com.ancientkira.mca.client.model.VillagerEntityModelMCA dancer
                && state instanceof com.ancientkira.mca.client.render.VillagerRenderState danceState
                && !com.ancientkira.mca.compat.PunchyMovesCompat.isDancingWithEmote(danceState)) {
            dancer.applyDancePose(danceState);
        }
        com.ancientkira.mca.client.model.CrossbowPoseGuard.repair(getParentModel(), state);
        VillagerStateHolder.require(state).mca$setHumanoidModelPose(HumanoidModelPose.capture(getParentModel()));
    }

    @Override
    public Identifier getSkin(S state) {
        return getSkin(VillagerVisuals.require(state));
    }

    public Identifier getSkin(VillagerVisuals visuals) {
        if (!MCA.isBlankString(visuals.skin())) {
            return cached(visuals.skin(), Identifier::parse);
        }

        int skin = (int) Math.clamp(visuals.skinGene() * 5, 0, 4);
        return cached("skins/skin/" + visuals.genderDataName() + "/" + skin + ".png", MCA::locate);
    }

    @Override
    public int getColor(S state, float tickDelta) {
        return getColor(VillagerVisuals.require(state), tickDelta);
    }

    public int getColor(VillagerVisuals visuals, float tickDelta) {
        int skinDye = visuals.skinDye();
        if (skinDye != 0xFF000000) {
            return visuals.sicknessProgress() > 0 ? ColorPalette.applyPurpleShift(skinDye, visuals.sicknessProgress()) : skinDye;
        }

        float albinism = visuals.albinism() ? 0.1f : 1.0f;

        return ColorPalette.SKIN.getColor(
                visuals.melaninGene() * albinism,
                visuals.hemoglobinGene() * albinism,
                visuals.skinInfectionProgress()
        );
    }
}
