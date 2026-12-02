package com.quanxiaoha.xiaohashu.user.biz.controller;

import com.quanxiaoha.framework.biz.context.holder.LoginUserContextHolder;
import com.quanxiaoha.framework.common.exception.BizException;
import com.quanxiaoha.framework.common.response.Response;
import com.quanxiaoha.xiaohashu.user.biz.domain.dataobject.UserDO;
import com.quanxiaoha.xiaohashu.user.biz.domain.mapper.UserDOMapper;
import com.quanxiaoha.xiaohashu.user.biz.enums.ResponseCodeEnum;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.Period;

/** 面向前端的公开用户资料，不返回手机号或密码。 */
@RestController
@RequestMapping("/user")
public class UserProfileController {
    @Resource
    private UserDOMapper userDOMapper;
    @Resource
    private com.quanxiaoha.xiaohashu.oss.api.FileReadFeignApi fileReadFeignApi;

    public record ProfileRequest(@Positive Long userId) {}

    public record ProfileResponse(Long userId, String xiaohashuId, String nickname,
                                  String avatar, LocalDate birthday, String backgroundImg,
                                  Integer sex, String introduction, Integer age) {}

    @PostMapping("/profile")
    public Response<ProfileResponse> profile(@Valid @RequestBody ProfileRequest request) {
        Long userId = request.userId() != null ? request.userId() : LoginUserContextHolder.getUserId();
        if (userId == null) {
            throw new BizException(ResponseCodeEnum.PARAM_NOT_VALID);
        }
        UserDO user = userDOMapper.selectByPrimaryKey(userId);
        if (user == null || Boolean.TRUE.equals(user.getIsDeleted())) {
            throw new BizException(ResponseCodeEnum.USER_NOT_FOUND);
        }
        Integer age = user.getBirthday() == null ? null
                : Math.max(0, Period.between(user.getBirthday(), LocalDate.now()).getYears());
        String avatar = user.getAvatar();
        String background = user.getBackgroundImg();
        if ((avatar != null && !avatar.isBlank()) || (background != null && !background.isBlank())) {
            var signed = fileReadFeignApi.sign(java.util.Arrays.asList(avatar, background));
            avatar = signed.get(0);
            background = signed.get(1);
        }
        return Response.success(new ProfileResponse(user.getId(), user.getXiaohashuId(),
                user.getNickname(), avatar, user.getBirthday(), background,
                user.getSex(), user.getIntroduction(), age));
    }
}
