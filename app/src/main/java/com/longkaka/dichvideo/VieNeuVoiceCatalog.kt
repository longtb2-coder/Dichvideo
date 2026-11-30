package com.longkaka.dichvideo

/** Preset voices shipped by the official VieNeu Turbo GGUF package. */
data class VieNeuVoice(
    val id: String,
    val name: String,
    val label: String
)

object VieNeuVoiceCatalog {
    const val DEFAULT_ID = "minh_quan_pro"

    val all = listOf(
        VieNeuVoice("adam_bua", "Adam bựa", "Nam • Bắc • Tự nhiên"),
        VieNeuVoice("truc_ly", "Trúc Ly", "Nữ • Bắc • Tự nhiên"),
        VieNeuVoice("anh_khoi", "Anh Khôi", "Nam • Bắc • Kể chuyện"),
        VieNeuVoice("mai_anh", "Mai Anh", "Nữ • Bắc • Tin tức"),
        VieNeuVoice("minh_quan_pro", "Minh Quân Pro", "Nam • Bắc • Tự nhiên"),
        VieNeuVoice("thuy_dung", "Thùy Dung", "Nữ • Nam • Tin tức"),
        VieNeuVoice("thien_tam_duc", "Thiền Tâm Đức", "Nam • Bắc • Kể chuyện"),
        VieNeuVoice("ngoc_huyen", "Ngọc Huyền", "Nữ • Bắc • Tự nhiên"),
        VieNeuVoice("quang_son", "Quang Sơn", "Nam • Trung • Tự nhiên"),
        VieNeuVoice("ngoc_tran", "Ngọc Trân", "Nữ • Trung • Tự nhiên"),
        VieNeuVoice("minh_duc", "Minh Đức", "Nam • Bắc • Tin tức"),
        VieNeuVoice("pham_tuyen", "Phạm Tuyên", "Nam • Bắc • Tự nhiên"),
        VieNeuVoice("thai_son", "Thái Sơn", "Nam • Nam • Kể chuyện"),
        VieNeuVoice("xuan_vinh", "Xuân Vĩnh", "Nam • Bắc • Tự nhiên"),
        VieNeuVoice("thanh_binh", "Thanh Bình", "Nam • Bắc • Kể chuyện"),
        VieNeuVoice("ngoc_linh", "Ngọc Linh", "Nữ • Bắc • Kể chuyện"),
        VieNeuVoice("doan_trang", "Đoan Trang", "Nữ • Bắc • Tự nhiên"),
        VieNeuVoice("thuc_doan", "Thục Đoan", "Nữ • Nam • Kể chuyện"),
        VieNeuVoice("minh_triet", "Minh Triết", "Nam • Nam • Tin tức"),
        VieNeuVoice("my_duyen", "Mỹ Duyên", "Nữ • Nam • Đọc truyện"),
        VieNeuVoice("quynh_anh", "Quỳnh Anh", "Nữ • Bắc • Đọc truyện"),
        VieNeuVoice("duc_tri", "Đức Trí", "Nam • Nam • Đọc truyện"),
        VieNeuVoice("kim_thanh", "Kim Thanh", "Nữ • Nam • Đọc truyện"),
        VieNeuVoice("adam", "Adam", "Nam • Nam • Tự nhiên"),
        VieNeuVoice("manh_dung", "Mạnh Dũng", "Nam • Bắc • Tự nhiên")
    )

    fun find(id: String): VieNeuVoice = all.firstOrNull { it.id == id }
        ?: all.first { it.id == DEFAULT_ID }
}
