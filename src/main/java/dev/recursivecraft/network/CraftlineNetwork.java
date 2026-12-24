package dev.recursivecraft.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class CraftlineNetwork {
    private CraftlineNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("89");
        registrar.playToServer(PlanningAlternativeInventory.Request.TYPE,PlanningAlternativeInventory.Request.CODEC,PlanningAlternativeInventory.Request::handle);
        registrar.playToClient(PlanningAlternativeInventory.Response.TYPE,PlanningAlternativeInventory.Response.CODEC,PlanningAlternativeInventory.Response::handle);
        registrar.playToServer(MossBusLinkPayloads.Action.TYPE,MossBusLinkPayloads.Action.CODEC,MossBusLinkPayloads.Action::handle);
        registrar.playToServer(ContainerPlannerLinkPayload.TYPE,ContainerPlannerLinkPayload.CODEC,ContainerPlannerLinkPayload::handle);
        registrar.playToClient(MossBusLinkPayloads.State.TYPE,MossBusLinkPayloads.State.CODEC,MossBusLinkPayloads.State::handle);
        registrar.playToClient(BindingFeedbackPayload.TYPE,BindingFeedbackPayload.CODEC,BindingFeedbackPayload::handle);
        registrar.playToServer(TouhouAltarPayloads.Action.TYPE,TouhouAltarPayloads.Action.CODEC,TouhouAltarPayloads.Action::handle);
        registrar.playToClient(TouhouAltarPayloads.State.TYPE,TouhouAltarPayloads.State.CODEC,TouhouAltarPayloads.State::handle);
        registrar.playToServer(ReplenishmentPayloads.Action.TYPE,ReplenishmentPayloads.Action.CODEC,ReplenishmentPayloads.Action::handle);
        registrar.playToClient(ReplenishmentPayloads.State.TYPE,ReplenishmentPayloads.State.CODEC,ReplenishmentPayloads.State::handle);
        registrar.playToClient(SearchPayloads.Mappings.TYPE,SearchPayloads.Mappings.CODEC,SearchPayloads.Mappings::handle);
        registrar.playToServer(FarmRetentionPayload.TYPE,FarmRetentionPayload.CODEC,FarmRetentionPayload::handle);
        registrar.playToServer(RecipeEditorPayloads.Batch.TYPE,RecipeEditorPayloads.Batch.CODEC,RecipeEditorPayloads.Batch::handle);
        registrar.playToServer(RecipeEditorPayloads.Action.TYPE,RecipeEditorPayloads.Action.CODEC,RecipeEditorPayloads.Action::handle);
        registrar.playToClient(RecipeEditorPayloads.State.TYPE,RecipeEditorPayloads.State.CODEC,RecipeEditorPayloads.State::handle);
        registrar.playToServer(MachineLayoutPayloads.Request.TYPE,MachineLayoutPayloads.Request.CODEC,MachineLayoutPayloads.Request::handle);
        registrar.playToClient(MachineLayoutPayloads.Permission.TYPE,MachineLayoutPayloads.Permission.CODEC,MachineLayoutPayloads.Permission::handle);
        registrar.playToServer(PowerNodePayloads.Action.TYPE,PowerNodePayloads.Action.CODEC,PowerNodePayloads.Action::handle);
        registrar.playToClient(PowerNodePayloads.State.TYPE,PowerNodePayloads.State.CODEC,PowerNodePayloads.State::handle);
        registrar.playToClient(MimeticChainPayloads.Trace.TYPE, MimeticChainPayloads.Trace.CODEC, MimeticChainPayloads.Trace::handle);
        registrar.playToServer(MimeticToolPayloads.Open.TYPE, MimeticToolPayloads.Open.CODEC, MimeticToolPayloads.Open::handle);
        registrar.playToServer(MimeticToolPayloads.Action.TYPE, MimeticToolPayloads.Action.CODEC, MimeticToolPayloads.Action::handle);
        registrar.playToServer(MimeticToolPayloads.MarkSilk.TYPE, MimeticToolPayloads.MarkSilk.CODEC, MimeticToolPayloads.MarkSilk::handle);
        registrar.playToServer(MimeticToolPayloads.SetAttribute.TYPE, MimeticToolPayloads.SetAttribute.CODEC, MimeticToolPayloads.SetAttribute::handle);
        registrar.playToClient(MimeticToolPayloads.State.TYPE, MimeticToolPayloads.State.CODEC, MimeticToolPayloads.State::handle);
        registrar.playToClient(MimeticToolPayloads.Used.TYPE, MimeticToolPayloads.Used.CODEC, MimeticToolPayloads.Used::handle);
        registrar.playToServer(BucketModePayloads.Action.TYPE,BucketModePayloads.Action.CODEC,BucketModePayloads.Action::handle);
        registrar.playToClient(BucketModePayloads.State.TYPE,BucketModePayloads.State.CODEC,BucketModePayloads.State::handle);
        registrar.playToServer(TerminalFeaturePayloads.Request.TYPE,TerminalFeaturePayloads.Request.CODEC,TerminalFeaturePayloads.Request::handle);
        registrar.playToClient(TerminalFeaturePayloads.Reply.TYPE,TerminalFeaturePayloads.Reply.CODEC,TerminalFeaturePayloads.Reply::handle);
        registrar.playToServer(TerminalConveniencePayloads.PickBlock.TYPE,
                TerminalConveniencePayloads.PickBlock.CODEC, TerminalConveniencePayloads.PickBlock::handle);
        registrar.playToServer(TerminalConveniencePayloads.RequestRecent.TYPE,
                TerminalConveniencePayloads.RequestRecent.CODEC, TerminalConveniencePayloads.RequestRecent::handle);
        registrar.playToClient(TerminalConveniencePayloads.Recent.TYPE,
                TerminalConveniencePayloads.Recent.CODEC, TerminalConveniencePayloads.Recent::handle);
        registrar.playToClient(ScannerResultPayload.TYPE,ScannerResultPayload.CODEC,ScannerResultPayload::handle);
        registrar.playToClient(ScannerViewPayload.TYPE, ScannerViewPayload.CODEC, ScannerViewPayload::handle);
        registrar.playToClient(MachineVisualPayload.TYPE,MachineVisualPayload.CODEC,MachineVisualPayload::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.Request.TYPE,
                NetworkLinkerUpgradePayloads.Request.CODEC, NetworkLinkerUpgradePayloads.Request::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.Configure.TYPE,
                NetworkLinkerUpgradePayloads.Configure.CODEC, NetworkLinkerUpgradePayloads.Configure::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.OpenWorkstation.TYPE,
                NetworkLinkerUpgradePayloads.OpenWorkstation.CODEC, NetworkLinkerUpgradePayloads.OpenWorkstation::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.ToggleMagnet.TYPE,
                NetworkLinkerUpgradePayloads.ToggleMagnet.CODEC, NetworkLinkerUpgradePayloads.ToggleMagnet::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.TransferToWorkstation.TYPE,
                NetworkLinkerUpgradePayloads.TransferToWorkstation.CODEC,
                NetworkLinkerUpgradePayloads.TransferToWorkstation::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.SelectWorkstation.TYPE,
                NetworkLinkerUpgradePayloads.SelectWorkstation.CODEC,
                NetworkLinkerUpgradePayloads.SelectWorkstation::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.WorkstationAction.TYPE,
                NetworkLinkerUpgradePayloads.WorkstationAction.CODEC,
                NetworkLinkerUpgradePayloads.WorkstationAction::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.PlaceCarried.TYPE,
                NetworkLinkerUpgradePayloads.PlaceCarried.CODEC,
                NetworkLinkerUpgradePayloads.PlaceCarried::handle);
        registrar.playToServer(NetworkLinkerUpgradePayloads.JeiFill.TYPE,
                NetworkLinkerUpgradePayloads.JeiFill.CODEC,
                NetworkLinkerUpgradePayloads.JeiFill::handle);
        registrar.playToClient(NetworkLinkerUpgradePayloads.State.TYPE,
                NetworkLinkerUpgradePayloads.State.CODEC, NetworkLinkerUpgradePayloads.State::handle);
        registrar.playToClient(SearchPayloads.EatenFoods.TYPE,
                SearchPayloads.EatenFoods.CODEC, SearchPayloads.EatenFoods::handle);
        registrar.playToServer(CraftlinePayloads.BindMachine.TYPE,
                CraftlinePayloads.BindMachine.CODEC, CraftlinePayloads.BindMachine::handle);
        registrar.playToServer(CraftlinePayloads.SetGooAutoRefill.TYPE,
                CraftlinePayloads.SetGooAutoRefill.CODEC, CraftlinePayloads.SetGooAutoRefill::handle);
        registrar.playToServer(CraftlinePayloads.RequestTerminal.TYPE,
                CraftlinePayloads.RequestTerminal.CODEC, CraftlinePayloads.RequestTerminal::handle);
        registrar.playToServer(CraftlinePayloads.OpenModTerminal.TYPE,
                CraftlinePayloads.OpenModTerminal.CODEC, CraftlinePayloads.OpenModTerminal::handle);
        registrar.playToServer(CraftlinePayloads.OpenAeTerminal.TYPE,
                CraftlinePayloads.OpenAeTerminal.CODEC, CraftlinePayloads.OpenAeTerminal::handle);
        registrar.playToServer(CraftlinePayloads.RequestPlan.TYPE,
                CraftlinePayloads.RequestPlan.CODEC, CraftlinePayloads.RequestPlan::handle);
        registrar.playToServer(CraftlinePayloads.CtrlTransferAeItem.TYPE,
                CraftlinePayloads.CtrlTransferAeItem.CODEC,
                CraftlinePayloads.CtrlTransferAeItem::handle);
        registrar.playToServer(CraftlinePayloads.RequestPlanChecklist.TYPE,
                CraftlinePayloads.RequestPlanChecklist.CODEC,
                CraftlinePayloads.RequestPlanChecklist::handle);
        registrar.playToServer(CraftlinePayloads.PlanFromJei.TYPE,
                CraftlinePayloads.PlanFromJei.CODEC, CraftlinePayloads.PlanFromJei::handle);
        registrar.playToServer(CraftlinePayloads.PlanJeiSelection.TYPE,
                CraftlinePayloads.PlanJeiSelection.CODEC, CraftlinePayloads.PlanJeiSelection::handle);
        registrar.playToServer(CraftlinePayloads.UpdateTreeSelection.TYPE,
                CraftlinePayloads.UpdateTreeSelection.CODEC, CraftlinePayloads.UpdateTreeSelection::handle);
        registrar.playToServer(CraftlinePayloads.UpdateRecipeAmount.TYPE,
                CraftlinePayloads.UpdateRecipeAmount.CODEC, CraftlinePayloads.UpdateRecipeAmount::handle);
        registrar.playToServer(CraftlinePayloads.PlanningProposal.TYPE,
                CraftlinePayloads.PlanningProposal.CODEC, CraftlinePayloads.PlanningProposal::handle);
        registrar.playToServer(CraftlinePayloads.MoveTerminalItem.TYPE,
                CraftlinePayloads.MoveTerminalItem.CODEC, CraftlinePayloads.MoveTerminalItem::handle);
        registrar.playToServer(CraftlinePayloads.SubmitOrder.TYPE,
                CraftlinePayloads.SubmitOrder.CODEC, CraftlinePayloads.SubmitOrder::handle);
        registrar.playToServer(CraftlinePayloads.SubmitBranchOrder.TYPE,
                CraftlinePayloads.SubmitBranchOrder.CODEC, CraftlinePayloads.SubmitBranchOrder::handle);
        registrar.playToServer(CraftlinePayloads.DeleteSavedPlan.TYPE,
                CraftlinePayloads.DeleteSavedPlan.CODEC, CraftlinePayloads.DeleteSavedPlan::handle);
        registrar.playToServer(CraftlinePayloads.CancelOrder.TYPE,
                CraftlinePayloads.CancelOrder.CODEC, CraftlinePayloads.CancelOrder::handle);
        registrar.playToServer(CraftlinePayloads.ToggleOrderPause.TYPE,
                CraftlinePayloads.ToggleOrderPause.CODEC, CraftlinePayloads.ToggleOrderPause::handle);
        registrar.playToServer(CraftlinePayloads.RestartOrder.TYPE,
                CraftlinePayloads.RestartOrder.CODEC, CraftlinePayloads.RestartOrder::handle);
        registrar.playToServer(CraftlinePayloads.AccelerateOrder.TYPE,
                CraftlinePayloads.AccelerateOrder.CODEC, CraftlinePayloads.AccelerateOrder::handle);
        registrar.playToServer(CraftlinePayloads.RequestOrderDetail.TYPE,
                CraftlinePayloads.RequestOrderDetail.CODEC, CraftlinePayloads.RequestOrderDetail::handle);
        registrar.playToServer(CraftlinePayloads.OpenOrderMachine.TYPE,
                CraftlinePayloads.OpenOrderMachine.CODEC, CraftlinePayloads.OpenOrderMachine::handle);
        registrar.playToServer(CraftlinePayloads.RequestMachineInference.TYPE,
                CraftlinePayloads.RequestMachineInference.CODEC, CraftlinePayloads.RequestMachineInference::handle);
        registrar.playToServer(CraftlinePayloads.TransferMachineInference.TYPE,
                CraftlinePayloads.TransferMachineInference.CODEC, CraftlinePayloads.TransferMachineInference::handle);
        registrar.playToServer(CraftlinePayloads.AutoRestockTrade.TYPE,
                CraftlinePayloads.AutoRestockTrade.CODEC, CraftlinePayloads.AutoRestockTrade::handle);
        registrar.playToServer(CraftlinePayloads.BulkContainerTransfer.TYPE,
                CraftlinePayloads.BulkContainerTransfer.CODEC, CraftlinePayloads.BulkContainerTransfer::handle);
        registrar.playToServer(CraftlinePayloads.RefillVanillaStation.TYPE,
                CraftlinePayloads.RefillVanillaStation.CODEC,
                CraftlinePayloads.RefillVanillaStation::handle);
        registrar.playToServer(EntityScanPayloads.RequestState.TYPE,
                EntityScanPayloads.RequestState.CODEC, EntityScanPayloads.RequestState::handle);
        registrar.playToServer(EntityScanPayloads.ToggleSelection.TYPE,
                EntityScanPayloads.ToggleSelection.CODEC, EntityScanPayloads.ToggleSelection::handle);
        registrar.playToServer(EntityScanPayloads.SetFabricatorTarget.TYPE,
                EntityScanPayloads.SetFabricatorTarget.CODEC, EntityScanPayloads.SetFabricatorTarget::handle);
        registrar.playToServer(ProjectionClipboardPayloads.Action.TYPE, ProjectionClipboardPayloads.Action.CODEC, ProjectionClipboardPayloads.Action::handle);
        registrar.playToClient(ProjectionClipboardPayloads.Data.TYPE, ProjectionClipboardPayloads.Data.CODEC, ProjectionClipboardPayloads.Data::handle);
        registrar.playToServer(ProjectionPayloads.Capture.TYPE,
                ProjectionPayloads.Capture.CODEC, ProjectionPayloads.Capture::handle);
        registrar.playToServer(ProjectionPayloads.Build.TYPE,
                ProjectionPayloads.Build.CODEC, ProjectionPayloads.Build::handle);
        registrar.playToClient(ProjectionPayloads.Result.TYPE,
                ProjectionPayloads.Result.CODEC, ProjectionPayloads.Result::handle);
        registrar.playToServer(ProjectionPayloads.RequestGap.TYPE,
                ProjectionPayloads.RequestGap.CODEC, ProjectionPayloads.RequestGap::handle);
        registrar.playToClient(ProjectionPayloads.Gap.TYPE,
                ProjectionPayloads.Gap.CODEC, ProjectionPayloads.Gap::handle);
        registrar.playToServer(ProjectionPayloads.RequestMissingMaterial.TYPE,
                ProjectionPayloads.RequestMissingMaterial.CODEC,
                ProjectionPayloads.RequestMissingMaterial::handle);
        registrar.playToClient(ProjectionPayloads.Animation.TYPE,
                ProjectionPayloads.Animation.CODEC, ProjectionPayloads.Animation::handle);
        registrar.playToServer(ProjectionPayloads.RequestHistory.TYPE,
                ProjectionPayloads.RequestHistory.CODEC, ProjectionPayloads.RequestHistory::handle);
        registrar.playToClient(ProjectionPayloads.History.TYPE,
                ProjectionPayloads.History.CODEC, ProjectionPayloads.History::handle);
        registrar.playToServer(ProjectionPayloads.Undo.TYPE,
                ProjectionPayloads.Undo.CODEC, ProjectionPayloads.Undo::handle);
        registrar.playToServer(ProjectionPayloads.Redo.TYPE,
                ProjectionPayloads.Redo.CODEC,ProjectionPayloads.Redo::handle);
        registrar.playToServer(ProjectionPayloads.CancelScan.TYPE,ProjectionPayloads.CancelScan.CODEC,ProjectionPayloads.CancelScan::handle);
        registrar.playToClient(ProjectionPayloads.BuildProgress.TYPE,ProjectionPayloads.BuildProgress.CODEC,ProjectionPayloads.BuildProgress::handle);
        registrar.playToClient(ProjectionPayloads.ScanProgress.TYPE,ProjectionPayloads.ScanProgress.CODEC,ProjectionPayloads.ScanProgress::handle);
        registrar.playToServer(ProjectionPayloads.ScanStructure.TYPE,
                ProjectionPayloads.ScanStructure.CODEC, ProjectionPayloads.ScanStructure::handle);
        registrar.playToServer(ProjectionPayloads.BuildStructure.TYPE,
                ProjectionPayloads.BuildStructure.CODEC, ProjectionPayloads.BuildStructure::handle);
        registrar.playToServer(ProjectionPayloads.SaveStructureBlueprint.TYPE,
                ProjectionPayloads.SaveStructureBlueprint.CODEC,
                ProjectionPayloads.SaveStructureBlueprint::handle);
        registrar.playToServer(ProjectionPayloads.ManageFile.TYPE,
                ProjectionPayloads.ManageFile.CODEC, ProjectionPayloads.ManageFile::handle);
        registrar.playToServer(EntityScanPayloads.SetSpawnerStat.TYPE,
                EntityScanPayloads.SetSpawnerStat.CODEC, EntityScanPayloads.SetSpawnerStat::handle);
        registrar.playToServer(LootFabricatorPayloads.Request.TYPE,
                LootFabricatorPayloads.Request.CODEC, LootFabricatorPayloads.Request::handle);
        registrar.playToServer(LootFabricatorPayloads.Select.TYPE,
                LootFabricatorPayloads.Select.CODEC, LootFabricatorPayloads.Select::handle);
        registrar.playToServer(EnchantmentExchangerPayloads.Request.TYPE,
                EnchantmentExchangerPayloads.Request.CODEC, EnchantmentExchangerPayloads.Request::handle);
        registrar.playToServer(EnchantmentExchangerPayloads.Store.TYPE,
                EnchantmentExchangerPayloads.Store.CODEC, EnchantmentExchangerPayloads.Store::handle);
        registrar.playToServer(EnchantmentExchangerPayloads.StripAll.TYPE,
                EnchantmentExchangerPayloads.StripAll.CODEC, EnchantmentExchangerPayloads.StripAll::handle);
        registrar.playToServer(EnchantmentExchangerPayloads.ApplyBatch.TYPE,
                EnchantmentExchangerPayloads.ApplyBatch.CODEC,
                EnchantmentExchangerPayloads.ApplyBatch::handle);
        registrar.playToServer(UtilityItemPayloads.ConfigureDetector.TYPE,
                UtilityItemPayloads.ConfigureDetector.CODEC,
                UtilityItemPayloads.ConfigureDetector::handle);
        registrar.playToServer(UtilityItemPayloads.ConfigureAutoLight.TYPE,
                UtilityItemPayloads.ConfigureAutoLight.CODEC,
                UtilityItemPayloads.ConfigureAutoLight::handle);
        registrar.playToServer(VillagerTradePayloads.Request.TYPE,
                VillagerTradePayloads.Request.CODEC, VillagerTradePayloads.Request::handle);
        registrar.playToServer(VillagerTradePayloads.Refresh.TYPE,
                VillagerTradePayloads.Refresh.CODEC, VillagerTradePayloads.Refresh::handle);
        registrar.playToServer(VillagerTradePayloads.Purchase.TYPE,
                VillagerTradePayloads.Purchase.CODEC, VillagerTradePayloads.Purchase::handle);
        registrar.playToClient(CraftlinePayloads.PlanPreview.TYPE,
                CraftlinePayloads.PlanPreview.CODEC, CraftlinePayloads.PlanPreview::handle);
        registrar.playToClient(CraftlinePayloads.PlanPreviewSegment.TYPE,
                CraftlinePayloads.PlanPreviewSegment.CODEC, CraftlinePayloads.PlanPreviewSegment::handle);
        registrar.playToClient(CraftlinePayloads.PlanChecklist.TYPE,
                CraftlinePayloads.PlanChecklist.CODEC, CraftlinePayloads.PlanChecklist::handle);
        registrar.playToServer(CraftlinePayloads.PlanningGraphAck.TYPE,
                CraftlinePayloads.PlanningGraphAck.CODEC, CraftlinePayloads.PlanningGraphAck::handle);
        registrar.playToServer(CraftlinePayloads.RequestPlanningGraph.TYPE,
                CraftlinePayloads.RequestPlanningGraph.CODEC, CraftlinePayloads.RequestPlanningGraph::handle);
        registrar.playToClient(CraftlinePayloads.PlanningSnapshot.TYPE,
                CraftlinePayloads.PlanningSnapshot.CODEC, CraftlinePayloads.PlanningSnapshot::handle);
        registrar.playToClient(CraftlinePayloads.TerminalState.TYPE,
                CraftlinePayloads.TerminalState.CODEC, CraftlinePayloads.TerminalState::handle);
        registrar.playToClient(CraftlinePayloads.OrderCompleted.TYPE,
                CraftlinePayloads.OrderCompleted.CODEC, CraftlinePayloads.OrderCompleted::handle);
        registrar.playToClient(CraftlinePayloads.SavedPlanReady.TYPE,
                CraftlinePayloads.SavedPlanReady.CODEC, CraftlinePayloads.SavedPlanReady::handle);
        registrar.playToClient(CraftlinePayloads.FtbQuestMissing.TYPE,
                CraftlinePayloads.FtbQuestMissing.CODEC, CraftlinePayloads.FtbQuestMissing::handle);
        registrar.playToClient(CraftlinePayloads.OrderDetail.TYPE,
                CraftlinePayloads.OrderDetail.CODEC, CraftlinePayloads.OrderDetail::handle);
        registrar.playToClient(OrderVisualsPayload.TYPE, OrderVisualsPayload.CODEC, OrderVisualsPayload::handle);
        registrar.playToClient(MycelialPayload.TYPE, MycelialPayload.CODEC, MycelialPayload::handle);
        registrar.playToClient(CraftlinePayloads.MachineInferenceState.TYPE,
                CraftlinePayloads.MachineInferenceState.CODEC, CraftlinePayloads.MachineInferenceState::handle);
        registrar.playToClient(CraftlinePayloads.ContainerAssistFeedback.TYPE,
                CraftlinePayloads.ContainerAssistFeedback.CODEC, CraftlinePayloads.ContainerAssistFeedback::handle);
        registrar.playToClient(CraftlinePayloads.RecipeIndexProgress.TYPE,
                CraftlinePayloads.RecipeIndexProgress.CODEC,
                CraftlinePayloads.RecipeIndexProgress::handle);
        registrar.playToClient(EntityScanPayloads.State.TYPE,
                EntityScanPayloads.State.CODEC, EntityScanPayloads.State::handle);
        registrar.playToClient(LootFabricatorPayloads.State.TYPE,
                LootFabricatorPayloads.State.CODEC, LootFabricatorPayloads.State::handle);
        registrar.playToClient(EnchantmentExchangerPayloads.State.TYPE,
                EnchantmentExchangerPayloads.State.CODEC, EnchantmentExchangerPayloads.State::handle);
        registrar.playToClient(UtilityItemPayloads.DetectorHighlights.TYPE,
                UtilityItemPayloads.DetectorHighlights.CODEC, UtilityItemPayloads.DetectorHighlights::handle);
        // 信息总览 · 电力信息：面板开着时按秒推快照，关掉停流。
        registrar.playToServer(PowerInfoPayloads.Toggle.TYPE,
                PowerInfoPayloads.Toggle.CODEC, PowerInfoPayloads.Toggle::handle);
        registrar.playToClient(PowerInfoPayloads.Snapshot.TYPE,
                PowerInfoPayloads.Snapshot.CODEC, PowerInfoPayloads.Snapshot::handle);
        registrar.playToClient(VillagerTradePayloads.State.TYPE,
                VillagerTradePayloads.State.CODEC, VillagerTradePayloads.State::handle);
        registrar.playToClient(VillagerTradePayloads.Result.TYPE,
                VillagerTradePayloads.Result.CODEC, VillagerTradePayloads.Result::handle);
        registrar.playToServer(ChunkMinerPayloads.Request.TYPE,
                ChunkMinerPayloads.Request.CODEC, ChunkMinerPayloads.Request::handle);
        registrar.playToServer(ChunkMinerPayloads.AddFilter.TYPE,
                ChunkMinerPayloads.AddFilter.CODEC, ChunkMinerPayloads.AddFilter::handle);
        registrar.playToServer(ChunkMinerPayloads.RemoveFilter.TYPE,
                ChunkMinerPayloads.RemoveFilter.CODEC, ChunkMinerPayloads.RemoveFilter::handle);
        registrar.playToServer(ChunkMinerPayloads.Probe.TYPE,
                ChunkMinerPayloads.Probe.CODEC, ChunkMinerPayloads.Probe::handle);
        registrar.playToServer(ChunkMinerPayloads.TakeOutput.TYPE,
                ChunkMinerPayloads.TakeOutput.CODEC, ChunkMinerPayloads.TakeOutput::handle);
        registrar.playToClient(ChunkMinerPayloads.FilterState.TYPE,
                ChunkMinerPayloads.FilterState.CODEC, ChunkMinerPayloads.FilterState::handle);
        registrar.playToClient(ChunkMinerPayloads.Readout.TYPE,
                ChunkMinerPayloads.Readout.CODEC, ChunkMinerPayloads.Readout::handle);
        // 选区系统：客户端只框选/瞄准，落盘与复核在服务端。
        registrar.playToServer(RegionPayloads.Confirm.TYPE,
                RegionPayloads.Confirm.CODEC, RegionPayloads.Confirm::handle);
        registrar.playToServer(RegionPayloads.Delete.TYPE,
                RegionPayloads.Delete.CODEC, RegionPayloads.Delete::handle);
        registrar.playToServer(RegionPayloads.Resize.TYPE,
                RegionPayloads.Resize.CODEC, RegionPayloads.Resize::handle);
        registrar.playToClient(RegionPayloads.State.TYPE,
                RegionPayloads.State.CODEC, RegionPayloads.State::handle);
        registrar.playToClient(RegionPayloads.Feedback.TYPE,
                RegionPayloads.Feedback.CODEC, RegionPayloads.Feedback::handle);
        registrar.playToClient(RegionPayloads.MagnetState.TYPE,
                RegionPayloads.MagnetState.CODEC, RegionPayloads.MagnetState::handle);
        // 加速选区那条镜像：**必须在这里注册**，否则登录同步时 NeoForge 会直接抛
        // 「Payload ... may not be sent to the client!」——那个异常发生在 PlayerLoggedInEvent
        // 里，会把整次登录打断，玩家看到的就是「无效的玩家数据」。
        registrar.playToClient(FeedingStatePayload.TYPE, FeedingStatePayload.CODEC, FeedingStatePayload::handle);
        registrar.playToClient(MiningProgressPayload.TYPE,MiningProgressPayload.CODEC,MiningProgressPayload::handle);
        registrar.playToClient(WorldInteractionVisualPayload.TYPE,WorldInteractionVisualPayload.CODEC,WorldInteractionVisualPayload::handle);
        registrar.playToClient(RegionPayloads.MiningState.TYPE, RegionPayloads.MiningState.CODEC, RegionPayloads.MiningState::handle);
        registrar.playToClient(RegionPayloads.AccelState.TYPE,
                RegionPayloads.AccelState.CODEC, RegionPayloads.AccelState::handle);
        // 自动种植站的 ApricityUI 页面通道。本包不引用任何 AUI 类，任何整合包都照常注册：
        // 没装 apricityui 时没人发 Probe，链路自然静默。
        registrar.playToClient(AutoFarmUiPayloads.Link.TYPE,
                AutoFarmUiPayloads.Link.CODEC, AutoFarmUiPayloads.Link::handle);
        registrar.playToClient(AutoFarmUiPayloads.Readout.TYPE,
                AutoFarmUiPayloads.Readout.CODEC, AutoFarmUiPayloads.Readout::handle);
        registrar.playToServer(AutoFarmUiPayloads.Probe.TYPE,
                AutoFarmUiPayloads.Probe.CODEC, AutoFarmUiPayloads.Probe::handle);
        registrar.playToServer(AutoFarmUiPayloads.Action.TYPE,
                AutoFarmUiPayloads.Action.CODEC, AutoFarmUiPayloads.Action::handle);
        // HNN 条件内容（自迭代模拟室 / 多合一战利品制造器）的网络包同样只在装了 HNN 时注册。
        if (net.neoforged.fml.ModList.get().isLoaded("hostilenetworks")) {
            dev.recursivecraft.content.HnnMachineContent.registerPayloads(registrar);
        }
        // 蜜蜂繁殖工厂：产出缓存 / 基因样本 / 流体都不走菜单槽位，靠这组包下发。
        if (net.neoforged.fml.ModList.get().isLoaded("productivebees")) {
            dev.recursivecraft.content.BeeFactoryContent.registerPayloads(registrar);
        }
    }
}
