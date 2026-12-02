import axios from "@/axios";
import { useUserStore } from '@/stores/user'

// 接口前缀
const API_PREFIX = '/note'

// 发布笔记
export function publishNote(note) {
    return axios.post(`${API_PREFIX}/note/publish`, note)
}

export function updateNote(note) {
    return axios.post(`${API_PREFIX}/note/update`, note)
}

export function deleteNote(id) {
    return axios.post(`${API_PREFIX}/note/delete`, {id})
}

// 获取发现页笔记数据
export function getDiscoverNotePageList(channelId, pageNo) {
    return axios.post(`${API_PREFIX}/discover/note/list`, {channelId, pageNo})
}

// 获取笔记详情
export function getNoteDetail(id) {
    return axios.post(`${API_PREFIX}/note/detail`, {id})
}

// 点赞笔记
export function likeNote(noteId) {
    return axios.post(`${API_PREFIX}/note/like`, {id: noteId})
}

// 取消点赞笔记
export function unlikeNote(noteId) {
    return axios.post(`${API_PREFIX}/note/unlike`, {id: noteId})
}

// 收藏笔记
export function collectNote(noteId) {
    return axios.post(`${API_PREFIX}/note/collect`, {id: noteId})
}

// 取消收藏笔记
export function uncollectNote(noteId) {
    return axios.post(`${API_PREFIX}/note/uncollect`, {id: noteId})
}

// 是否点赞、收藏
export function isLikedAndCollectedData(noteId) {
    return axios.post(`${API_PREFIX}/note/isLikedAndCollectedData`, {noteId})
}

// 获取个人主页笔记数据
export function getProfileNotePageList(type, userId, pageNo) {
    if (type === 2 || type === 3) {
        const currentUserId = useUserStore().profile.userId
        // 现有互动列表只允许查看自己，不能把自己的列表展示为其他用户的列表。
        if (!currentUserId || String(currentUserId) !== String(userId)) {
            return Promise.resolve({success: false, data: [], message: '仅支持查看自己的点赞和收藏'})
        }
        return axios.post(`${API_PREFIX}/note/${type === 2 ? 'collect' : 'like'}/list`, {pageNo, pageSize: 10})
            .then(res => ({...res, data: res.data?.map(note => ({
                ...note, id: note.noteId, cover: note.cover,
                imgUris: Array.isArray(note.imgUris) ? note.imgUris : (note.imgUris ? note.imgUris.split(',') : []),
            }))}))
    }
    return axios.post(`${API_PREFIX}/profile/note/list`, {type, userId, pageNo})
}

