import { computed, onMounted, ref, watch } from "vue";
import { authState } from "../stores/auth";
import { request, errorMessage } from "../api/http";
import { notify, useCampus } from "./useCampus";

const ids = ref<string[]>([]);
const pending = ref(false);
const owner = computed(()=>authState.user?.id);
let generation = 0;
watch(owner,()=>{ generation++; ids.value=[]; pending.value=false; },{flush:"sync"});

export function useFavorites(){
  const {isDemo} = useCampus();
  const enabled = () => !isDemo && !!owner.value && authState.user?.role!=="RESOURCE_ADMIN";
  async function refresh(){
    if (!enabled() || pending.value) return;
    const current=++generation;
    try {
      const result=await request<string[]>("/favorites");
      if(current===generation) ids.value=result;
    } catch(e){ if(current===generation) notify(errorMessage(e)); }
  }
  async function toggle(id:string){
    if(pending.value || !enabled()) return;
    const current=++generation;
    pending.value=true;
    try {
      const added=await request<boolean>("/favorites/"+encodeURIComponent(id),{
        method:ids.value.includes(id)?"DELETE":"PUT"
      });
      if(current!==generation) return;
      const others=ids.value.filter(x=>x!==id);
      ids.value=added?[id,...others]:others;
      notify(added?"已收藏，可在个人中心查看":"已取消收藏");
    } catch(e){ if(current===generation) notify(errorMessage(e)); }
    finally {if(current===generation) pending.value=false;}
  }
  onMounted(refresh);
  return {ids,pending,toggle,refresh};
}
