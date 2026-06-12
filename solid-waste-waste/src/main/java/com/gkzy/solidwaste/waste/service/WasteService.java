package com.gkzy.solidwaste.waste.service;

import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.waste.dto.WasteDetailVO;
import com.gkzy.solidwaste.waste.dto.WastePublishDTO;
import com.gkzy.solidwaste.waste.dto.WasteQueryDTO;
import com.gkzy.solidwaste.waste.entity.WasteInfo;

/**
 * 固废信息服务接口
 */
public interface WasteService {

    /** 发布固废信息 */
    void publish(Long producerId, WastePublishDTO dto);

    /** 修改固废信息 */
    void update(Long wasteId, WastePublishDTO dto);

    /** 下架固废信息 */
    void offline(Long wasteId);

    /** 分页查询固废列表 — 多维筛选（索引优化+SQL重构） */
    PageResult<WasteDetailVO> queryList(WasteQueryDTO query);

    /** 查询固废详情 */
    WasteDetailVO getDetail(Long wasteId);

    /** 查询指定产生企业的固废列表 */
    PageResult<WasteInfo> queryByProducer(Long producerId, Integer page, Integer size);
}
