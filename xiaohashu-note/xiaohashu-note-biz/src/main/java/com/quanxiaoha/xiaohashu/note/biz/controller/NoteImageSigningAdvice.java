package com.quanxiaoha.xiaohashu.note.biz.controller;

import com.quanxiaoha.framework.common.response.Response;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindNoteDetailRspVO;
import com.quanxiaoha.xiaohashu.note.biz.model.vo.FindInteractionNoteListRspVO;
import com.quanxiaoha.xiaohashu.note.biz.rpc.UserRpcService;
import com.quanxiaoha.xiaohashu.oss.api.FileReadFeignApi;
import jakarta.annotation.Resource;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import java.util.List;

/** 在可见性校验和缓存读取之后签名，避免短期凭据进入共享详情缓存。 */
@RestControllerAdvice(assignableTypes = {NoteController.class, NoteBrowseController.class})
public class NoteImageSigningAdvice implements ResponseBodyAdvice<Object> {
    @Resource private FileReadFeignApi signer;
    @Resource private UserRpcService userRpcService;
    @Resource private com.quanxiaoha.xiaohashu.note.biz.service.impl.NoteCardStateService cardState;
    public boolean supports(MethodParameter p, Class<? extends HttpMessageConverter<?>> c) { return true; }
    public Object beforeBodyWrite(Object body, MethodParameter p, MediaType m,
            Class<? extends HttpMessageConverter<?>> c, ServerHttpRequest req, ServerHttpResponse res) {
        if (!(body instanceof Response<?> response) || !response.isSuccess()) return body;
        if (response.getData() instanceof FindNoteDetailRspVO detail) {
            var media = new java.util.ArrayList<String>();
            if (detail.getImgUris() != null) media.addAll(detail.getImgUris());
            int imageCount = media.size();
            media.add(detail.getAvatar());
            var signed = signer.sign(media);
            if (detail.getImgUris() != null) detail.setImgUris(new java.util.ArrayList<>(signed.subList(0, imageCount)));
            detail.setAvatar(signed.get(imageCount));
            res.getHeaders().setCacheControl("no-store");
        } else if (response.getData() instanceof List<?> list && !list.isEmpty()
                && list.get(0) instanceof NoteBrowseController.Card) {
            List<NoteBrowseController.Card> cards = list.stream().map(NoteBrowseController.Card.class::cast).toList();
            var media = new java.util.ArrayList<String>();
            for (var card : cards) { media.add(card.cover()); media.add(card.avatar()); }
            List<String> signedMedia = signer.sign(media);
            java.util.ArrayList<NoteBrowseController.Card> signed = new java.util.ArrayList<>();
            for (int i = 0; i < cards.size(); i++) {
                var card = cards.get(i);
                var state = cardState.find(Long.parseLong(card.id()), com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder.getUserId());
                signed.add(new NoteBrowseController.Card(card.id(), card.title(), card.creatorId(), card.type(),
                        signedMedia.get(i * 2), card.videoUri(), card.nickname(), signedMedia.get(i * 2 + 1), state.likeTotal(), state.liked(), state.countsAvailable()));
            }
            res.getHeaders().setCacheControl("no-store");
            return Response.success(signed);
        }
        if (response.getData() instanceof List<?> list && !list.isEmpty()
                && list.get(0) instanceof FindInteractionNoteListRspVO) {
            var items = list.stream().map(FindInteractionNoteListRspVO.class::cast).toList();
            var covers = items.stream().map(item -> item.getImgUris() == null
                    ? null : item.getImgUris().split(",", 2)[0]).toList();
            var authors = new java.util.HashMap<Long, com.quanxiaoha.xiaohashu.user.dto.resp.FindUserByIdRspDTO>();
            for (int i = 0; i < items.size(); i++) {
                var item = items.get(i);
                var state = cardState.find(item.getNoteId(), com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder.getUserId());
                item.setLikeTotal(state.likeTotal());
                item.setLiked(state.liked());
                item.setCountsAvailable(state.countsAvailable());
                item.setCover(covers.get(i));
                var author = authors.computeIfAbsent(item.getCreatorId(), userRpcService::findById);
                if (author != null) {
                    item.setNickname(author.getNickName());
                    item.setAvatar(author.getAvatar());
                }
            }
            var media = new java.util.ArrayList<String>();
            for (var item : items) { media.add(item.getCover()); media.add(item.getAvatar()); }
            var signed = signer.sign(media);
            for (int i = 0; i < items.size(); i++) {
                items.get(i).setCover(signed.get(i * 2));
                items.get(i).setAvatar(signed.get(i * 2 + 1));
            }
            res.getHeaders().setCacheControl("no-store");
        }
        return body;
    }
}
