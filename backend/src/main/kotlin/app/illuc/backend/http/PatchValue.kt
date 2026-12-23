package app.illuc.backend.http

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull

/**
 * Distinguishes between an omitted JSON property ([Unset]), an explicit JSON `null` ([Null]),
 * and a provided non-null value ([Present]) for PATCH requests.
 */
@Serializable(with = PatchValueSerializer::class)
sealed interface PatchValue<out T> {
    data object Unset : PatchValue<Nothing>
    data object Null : PatchValue<Nothing>
    data class Present<T>(val value: T) : PatchValue<T>

    fun <R> mapPresent(transform: (T) -> R): PatchValue<R> =
        when (this) {
            Unset -> Unset
            Null -> Null
            is Present -> Present(transform(value))
        }
}

@OptIn(ExperimentalSerializationApi::class)
class PatchValueSerializer<T>(
    private val valueSerializer: KSerializer<T>,
) : KSerializer<PatchValue<T>> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("PatchValue<${valueSerializer.descriptor.serialName}>")

    override fun serialize(encoder: Encoder, value: PatchValue<T>) {
        when (value) {
            PatchValue.Unset -> throw SerializationException("Cannot directly serialize PatchValue.Unset.")
            PatchValue.Null -> {
                if (encoder is JsonEncoder) {
                    encoder.encodeJsonElement(JsonNull)
                } else {
                    encoder.encodeNull()
                }
            }
            is PatchValue.Present -> valueSerializer.serialize(encoder, value.value)
        }
    }

    override fun deserialize(decoder: Decoder): PatchValue<T> {
        if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            if (element is JsonNull) {
                return PatchValue.Null
            }
            return PatchValue.Present(decoder.json.decodeFromJsonElement(valueSerializer, element))
        }
        return if (!decoder.decodeNotNullMark()) {
            decoder.decodeNull()
            PatchValue.Null
        } else {
            PatchValue.Present(valueSerializer.deserialize(decoder))
        }
    }
}
