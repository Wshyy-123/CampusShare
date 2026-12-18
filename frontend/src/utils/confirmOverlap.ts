export function confirmOverlap(message: string): Promise<boolean> {
  return new Promise(resolve => {
    const dialog = document.createElement("dialog");
    dialog.className = "overlap-warning";
    dialog.setAttribute("aria-label", "预约时间重叠");
    const heading = document.createElement("h2");
    heading.textContent = "这段时间已有其他预约";
    const details = document.createElement("p");
    details.textContent = message;
    const hint = document.createElement("p");
    hint.textContent = "继续后两笔预约都会保留，请留意各自的到场期限。";
    const actions = document.createElement("div");
    for (const [label, value] of [["返回修改", "edit"], ["仍然预约", "continue"]] as const) {
      const button = document.createElement("button");
      button.className = "button " + (value === "edit" ? "primary" : "secondary");
      button.textContent = label;
      button.onclick = () => dialog.close(value);
      actions.append(button);
    }
    dialog.append(heading, details, hint, actions);
    document.body.append(dialog);
    dialog.onclose = () => {
      dialog.remove();
      resolve(dialog.returnValue === "continue");
    };
    dialog.showModal();
  });
}
