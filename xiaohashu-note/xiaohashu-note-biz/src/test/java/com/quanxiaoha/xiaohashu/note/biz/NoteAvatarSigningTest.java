package com.quanxiaoha.xiaohashu.note.biz;

import com.quanxiaoha.framework.common.response.Response;
import com.quanxiaoha.xiaohashu.note.biz.controller.*;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.*;
import com.quanxiaoha.xiaohashu.note.biz.rpc.UserRpcService;
import com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteCardStateService;
import com.quanxiaoha.xiaohashu.oss.api.FileReadFeignApi;
import com.quanxiaoha.xiaohashu.user.dto.resp.FindUserByIdRspDTO;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoteAvatarSigningTest {
    @Test void signsAvatarForDetailCardsAndInteractionLists() {
        var advice = new NoteImageSigningAdvice();
        var signer = mock(FileReadFeignApi.class);
        var users = mock(UserRpcService.class);
        var states = mock(NoteCardStateService.class);
        var response = mock(ServerHttpResponse.class);
        when(response.getHeaders()).thenReturn(new HttpHeaders());
        when(signer.sign(anyList())).thenAnswer(call -> ((List<String>)call.getArgument(0)).stream()
                .map(url -> url == null || url.isBlank() ? url : url+"?signed=1").toList());
        when(states.find(anyLong(), nullable(Long.class))).thenReturn(new NoteCardStateService.State(0L, false, true));
        ReflectionTestUtils.setField(advice, "signer", signer);
        ReflectionTestUtils.setField(advice, "userRpcService", users);
        ReflectionTestUtils.setField(advice, "cardState", states);
        var detail = FindNoteDetailRspVO.builder().avatar("avatar").imgUris(List.of("image")).build();
        advice.beforeBodyWrite(Response.success(detail), null, MediaType.APPLICATION_JSON, null, null, response);
        assertEquals("avatar?signed=1", detail.getAvatar());
        assertEquals(List.of("image?signed=1"), detail.getImgUris());
        var video = FindNoteDetailRspVO.builder().avatar("avatar").build();
        advice.beforeBodyWrite(Response.success(video), null, MediaType.APPLICATION_JSON, null, null, response);
        assertEquals("avatar?signed=1", video.getAvatar());
        assertNull(video.getImgUris());
        var card = new NoteBrowseController.Card("42", "title", 100L, 0, "cover", null, "name", "avatar", null, false, false);
        var result = (Response<?>)advice.beforeBodyWrite(Response.success(List.of(card)), null, MediaType.APPLICATION_JSON, null, null, response);
        var signedCard = (NoteBrowseController.Card)((List<?>)result.getData()).get(0);
        assertEquals("avatar?signed=1", signedCard.avatar());
        assertEquals("cover?signed=1", signedCard.cover());
        assertEquals("avatar", card.avatar());
        var author = new FindUserByIdRspDTO();
        author.setAvatar("avatar");
        when(users.findById(100L)).thenReturn(author);
        var item = new FindInteractionNoteListRspVO();
        item.setNoteId(42L); item.setCreatorId(100L); item.setImgUris("cover,image2");
        advice.beforeBodyWrite(Response.success(List.of(item)), null, MediaType.APPLICATION_JSON, null, null, response);
        assertEquals("avatar?signed=1", item.getAvatar());
        assertEquals("cover?signed=1", item.getCover());
        assertEquals("avatar", author.getAvatar());
    }
}
