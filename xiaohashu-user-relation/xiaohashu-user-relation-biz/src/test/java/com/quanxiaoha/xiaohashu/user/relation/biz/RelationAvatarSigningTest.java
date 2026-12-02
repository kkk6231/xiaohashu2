package com.quanxiaoha.xiaohashu.user.relation.biz;

import com.quanxiaoha.framework.common.response.PageResponse;
import com.quanxiaoha.xiaohashu.oss.api.FileReadFeignApi;
import com.quanxiaoha.xiaohashu.user.relation.biz.controller.RelationController;
import com.quanxiaoha.xiaohashu.user.relation.biz.model.vo.*;
import com.quanxiaoha.xiaohashu.user.relation.biz.service.RelationService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RelationAvatarSigningTest {
    @Test void signsBothRelationListsAndPreservesEmptyAvatars() {
        var controller = new RelationController();
        var service = mock(RelationService.class);
        var signer = mock(FileReadFeignApi.class);
        ReflectionTestUtils.setField(controller, "relationService", service);
        ReflectionTestUtils.setField(controller, "avatarSigner", signer);
        when(signer.sign(List.of("avatar"))).thenReturn(List.of("avatar?signed=1"));
        var following = FindFollowingUserRspVO.builder().userId(100L).avatar("avatar").build();
        when(service.findFollowingList(any())).thenReturn(PageResponse.success(List.of(following), 1, 1L, 10));
        assertEquals("avatar?signed=1", controller.findFollowingList(new FindFollowingListReqVO()).getData().get(0).getAvatar());
        var fan = FindFansUserRspVO.builder().userId(100L).avatar("avatar").build();
        when(service.findFansList(any())).thenReturn(PageResponse.success(List.of(fan), 1, 1L, 10));
        assertEquals("avatar?signed=1", controller.findFansList(new FindFansListReqVO()).getData().get(0).getAvatar());
        following.setAvatar(null);
        assertNull(controller.findFollowingList(new FindFollowingListReqVO()).getData().get(0).getAvatar());
        verify(signer, times(2)).sign(anyList());
    }
}
