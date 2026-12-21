<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type { SpaceKind } from "../../types/campus";
import { sceneUrl, spaceScene } from "../../utils/spacePhotos";
import IllustratedSpaceScene from "./IllustratedSpaceScene.vue";
const props = defineProps<{
  kind: SpaceKind;
  variant: number;
  resourceType?: string;
  code?: string;
  area?: string;
}>();
const failed = ref(false);
const photo = computed(() =>
  spaceScene(props.kind, props.resourceType, props.code, props.area),
);
watch(photo, () => {
  failed.value = false;
});
</script>
<template>
  <div
    class="space-scene scene-photo"
    :class="kind.toLowerCase()"
    aria-hidden="true"
    :data-resource-type="resourceType"
    :data-scene="photo"
  >
    <img
      v-if="!failed"
      :src="sceneUrl(photo)"
      alt=""
      width="1600"
      height="900"
      loading="lazy"
      decoding="async"
      @error="failed = true"
    />
    <IllustratedSpaceScene v-else :kind="kind" :variant="variant" />
  </div>
</template>
