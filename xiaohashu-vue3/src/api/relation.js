import axios from "@/axios";

// 接口前缀
const API_PREFIX = '/relation/relation'

// 关注用户
export function followUser(followUserId) {
    return axios.post(`${API_PREFIX}/follow`, {followUserId})
}

export function unfollowUser(unfollowUserId) {
    return axios.post(`${API_PREFIX}/unfollow`, {unfollowUserId})
}

export function getRelationCount(userId) {
    return axios.get(`${API_PREFIX}/count`, {params: {userId}})
}

export function getFollowingStatus(fromUserId, toUserId) {
    return axios.get(`${API_PREFIX}/status`, {params: {fromUserId, toUserId}})
}

export function getFollowingStatuses(userId, targetUserIds) {
    return axios.post(`${API_PREFIX}/following/status/batch`, {userId, targetUserIds})
}

// 获取关注列表
export function getFollowingList(userId, pageNo) {
    return axios.post(`${API_PREFIX}/following/list`, {userId, pageNo, pageSize: 10})
}

// 获取粉丝列表
export function getFansList(userId, pageNo) {
    return axios.post(`${API_PREFIX}/fans/list`, {userId, pageNo, pageSize: 10})
}


