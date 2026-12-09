package com.sbr.avatar;

import java.io.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Bridges a future authenticated transport to the existing private inbox; never queues itself. */
final class HubDirectInboxTransfer {
 interface Transport {
  JSONObject receive(HubDirectTransferJob.Asset asset,HubDirectPngResponse.Range range,HubAssetInbox inbox,HubAssetInbox.PngDecoder decoder,BooleanSupplier permitted)throws Exception;
 }
 private static HubDirectTransferJob.State state(JSONObject value,HubDirectTransferJob.Asset asset)throws Exception{
  if(!asset.hash.equals(value.getString("sha256"))||asset.bytes!=value.getInt("total_bytes"))throw new IOException("Direct inbox identity mismatch");
  return new HubDirectTransferJob.State(value.getInt("next_offset"),value.getBoolean("ready"));
 }
 static HubDirectTransferJob.Result run(HubAssetInbox inbox,List<HubDirectTransferJob.Asset> assets,int maxResponse,Transport transport,HubDirectTransferJob.Progress progress,BooleanSupplier permitted)throws Exception{
  if(inbox==null||transport==null)throw new IOException("Direct transfer input");
  HubAssetInbox.PngDecoder decoder=HubCreatorPixels::validateDirectPng;
  return HubDirectTransferJob.run(assets,maxResponse,
   (asset,allow)->state(inbox.directStatus(asset.hash,asset.bytes,allow,decoder),asset),
   (asset,range,allow)->state(transport.receive(asset,range,inbox,decoder,allow),asset),
   progress,permitted);
 }
}
