import { createApp } from "vue";
import "./style.css";
import "./styles/product.css";
import "./styles/light.css";
import App from "./App.vue";
import router from "./router";

createApp(App).use(router).mount("#app");
